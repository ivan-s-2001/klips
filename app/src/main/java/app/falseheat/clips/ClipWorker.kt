package app.falseheat.clips

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

private const val CHANNEL = "clips_downloads"
private fun workName(id: String) = "clip:$id"
internal fun hasConsent(context: Context): Boolean = context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getBoolean("rights", false)
internal fun saveConsent(context: Context, accepted: Boolean) { context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putBoolean("rights", accepted).apply() }

internal fun downloadNotificationsAvailable(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal enum class PendingShareOpen { OPENED, ALREADY_CLAIMED, SILENT, UNAVAILABLE, FAILED }

internal object ClipQueue {
    private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun enqueue(context: Context, id: String, replace: Boolean = false, quick: Boolean = false) {
        val builder = OneTimeWorkRequestBuilder<ClipWorker>()
            .setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        if (quick) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(context).enqueueUniqueWork(workName(id), if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, builder.build())
    }

    /** Called only by the explicit no-display share Activity. Persist before
     * returning to the source; active duplicate shares use the same durable row. */
    fun addFromShare(context: Context, link: ClipLink, quality: Quality, requireNotifications: Boolean = true): String {
        check(hasConsent(context) && (!requireNotifications || downloadNotificationsAvailable(context)))
        val db = ClipStore.get(context)
        val id = db.createRouted(link, quality, sharePending = true, cobaltEndpoint = CobaltPrefs.selected(context)?.value)
        try {
            // Post an immediate queue notification without waiting for network/worker scheduling.
            // Never replace an active job's progress with an indeterminate queued state.
            if (db.find(id)?.state == ClipState.QUEUED && downloadNotificationsAvailable(context)) {
                val manager = context.getSystemService(NotificationManager::class.java)
                ensureDownloadChannel(manager)
                runCatching { manager.notify(notificationId(id), downloadProgressNotification(context, id, -1, queued = true)) }
            }
            val row = db.find(id)
            if (row?.state == ClipState.DONE) postCompletionNotification(context,id,row.silent)
            else enqueue(context, id, quick = true)
        } catch (failure: Exception) {
            context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
            db.fail(id, ClipError.INTERRUPTED)
            throw failure
        }
        return id
    }

    suspend fun add(context: Context, link: ClipLink, quality: Quality, sharePending: Boolean = false): String = withContext(Dispatchers.IO) {
        check(hasConsent(context))
        val db = ClipStore.get(context)
        val id = db.createRouted(link, quality, sharePending, CobaltPrefs.selected(context)?.value)
        val row = db.find(id)
        if (row?.state == ClipState.DONE) {
            if (sharePending) postCompletionNotification(context,id,row.silent)
        } else enqueue(context, id)
        id
    }

    suspend fun recover(context: Context) = withContext(Dispatchers.IO) {
        if (!hasConsent(context)) return@withContext
        ClipStore.get(context).all().filter { !it.state.terminal }.forEach { enqueue(context, it.id) }
    }

    /** Called only by foreground ShareActivity or direct user-tapped notification Activity.
     * Durable claim prevents two activities or a rotation from opening two choosers.
     * On start failure restore the original pending action. If Android kills the
     * process between claim and launch, the clip remains explicitly shareable in Gallery.
     */
    fun openPendingShare(activity: android.app.Activity, id: String, allowSilent: Boolean): PendingShareOpen {
        val db = ClipStore.get(activity.applicationContext)
        val row = db.effective(id) ?: return PendingShareOpen.UNAVAILABLE
        val uri = row.uri?.let(Uri::parse) ?: return PendingShareOpen.UNAVAILABLE
        if (row.state != ClipState.DONE || uri.scheme != "content" || uri.authority != "media" ||
            ClipGallery.pending(activity.contentResolver, uri) != false) return PendingShareOpen.UNAVAILABLE
        if (row.silent && !allowSilent) return PendingShareOpen.SILENT
        if (!db.claimPendingShare(row.id)) return PendingShareOpen.ALREADY_CLAIMED
        return if (ClipGallery.share(activity, uri)) {
            activity.getSystemService(NotificationManager::class.java).cancel(notificationId(row.id) xor 0x20000000)
            PendingShareOpen.OPENED
        } else {
            if (db.restorePendingShare(row.id)) postCompletionNotification(activity.applicationContext, row.id, row.silent)
            PendingShareOpen.FAILED
        }
    }

    fun markShareOpened(context: Context, id: String) {
        val app = context.applicationContext
        queueScope.launch {
            if (ClipStore.get(app).markShareOpened(id))
                app.getSystemService(NotificationManager::class.java).cancel(notificationId(id) xor 0x20000000)
        }
    }

    fun revokeConsent(context: Context) {
        val app = context.applicationContext
        saveConsent(app, false)
        // Process-owned scope: leaving Settings must not cancel the user's revoke operation.
        queueScope.launch {
            val store = ClipStore.get(app)
            store.all().forEach { row ->
                if (!hasConsent(app)) {
                    if (!row.state.terminal) cancel(app, row.id)
                    else if (row.state == ClipState.DONE && row.sharePending) markShareOpened(app, row.id)
                }
            }
        }
    }

    fun cancel(context: Context, id: String) {
        val db = ClipStore.get(context)
        val record = db.find(id) ?: return
        if (!db.cancel(id)) return
        ClipEngine.stop(id)
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
        record.uri?.let { ClipGallery.deletePending(context.contentResolver, Uri.parse(it)) }
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
    }

    fun retry(context: Context, id: String) {
        if (!hasConsent(context)) return
        val db = ClipStore.get(context)
        val row = db.effective(id) ?: return
        row.uri?.let { ClipGallery.deletePending(context.contentResolver, Uri.parse(it)) }
        val fresh = db.retryFresh(row.id,CobaltPrefs.selected(context)?.value) ?: return
        val next = db.find(fresh)
        if(next?.state==ClipState.DONE) postCompletionNotification(context,fresh,next.silent)
        else enqueue(context,fresh)
    }
}

class CancelDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        if (!runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false)) return
        val result = goAsync()
        Thread { try { ClipQueue.cancel(context.applicationContext, id) } finally { result.finish() } }.start()
    }
}

private fun notificationId(id: String): Int = (id.hashCode() and 0x7fffffff).coerceAtLeast(1)

private fun ensureDownloadChannel(manager: NotificationManager) {
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Загрузки Клипс", NotificationManager.IMPORTANCE_LOW))
}

/** yt-dlp may reset the reported percentage between media streams. */
internal fun nextDisplayProgress(previous: Int, raw: Int, finished: Boolean = false): Int? {
    val next = if (finished) 100 else raw.coerceIn(0, 99)
    return next.takeIf { it > previous }
}
private fun downloadProgressNotification(context: Context, id: String, percent: Int, queued: Boolean = false): Notification {
    // Include a unique intent data URI to avoid PendingIntent identity collisions.
    val intent = Intent(context, CancelDownloadReceiver::class.java).putExtra("id", id)
        .setData(Uri.parse("klips://cancel/$id"))
    val cancel = PendingIntent.getBroadcast(context, notificationId(id), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_download)
        .setContentTitle(if (queued) "Видео в очереди" else "Сохраняем видео")
        .setContentText(if (queued) "Ожидает загрузки" else if (percent >= 100) "Сохраняем видео" else if (percent >= 0) "$percent%" else "Подготовка…")
        .setOnlyAlertOnce(true).setOngoing(true).setProgress(100, percent.coerceAtLeast(0), percent !in 0..99)
        .addAction(0, "Отмена", cancel).build()
}

internal fun shareResultIntent(context: Context, id: String): Intent =
    Intent(context, ShareResultActivity::class.java).putExtra("id", id)
        .setData(Uri.parse("klips://share-result/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

private fun postCompletionNotification(context: Context, id: String, silent: Boolean) {
    val db = ClipStore.get(context)
    if (db.find(id)?.sharePending != true) return
    val manager = context.getSystemService(NotificationManager::class.java)
    ensureDownloadChannel(manager)
    val intent = shareResultIntent(context, id)
    val share = PendingIntent.getActivity(context, notificationId(id), intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT)
    val action = if (silent) "Поделиться без звука" else "Поделиться видео"
    val completionId = notificationId(id) xor 0x20000000
    runCatching {
        manager.notify(completionId, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download).setContentTitle(if (silent) "Источник только без звука" else "Видео сохранено")
            .setContentText(action).setContentIntent(share).setAutoCancel(true).addAction(0, action, share).build())
        // A visible Activity can claim the durable row between DB commit and
        // posting. Never leave a stale clickable completion behind.
        if (db.find(id)?.sharePending != true) manager.cancel(completionId)
    }
}

class ClipWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val ctx = applicationContext
    private val db = ClipStore.get(ctx)
    private val resolver = ctx.contentResolver
    private val manager = ctx.getSystemService(NotificationManager::class.java)

    // Required for expedited WorkManager jobs on Android versions before API 31.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val id = requireNotNull(inputData.getString("id"))
        channel()
        return ForegroundInfo(notificationId(id), progressNotification(id, -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    override suspend fun doWork(): Result = oneDownload.withLock {
        val id = inputData.getString("id") ?: return@withLock Result.failure()
        val initial = withContext(Dispatchers.IO) { db.find(id) } ?: return@withLock Result.success()
        if (initial.state.terminal) return@withLock Result.success()
        // Recover partial/visible publication after process death. Never delete visible gallery media.
        if (initial.state == ClipState.PUBLISHING && initial.uri != null) {
            val uri = Uri.parse(initial.uri)
            val visible = withContext(Dispatchers.IO) { ClipGallery.pending(resolver, uri) == false }
            if (visible) {
                val completed = withContext(Dispatchers.IO) { db.commit(id, uri.toString()) {} }
                if (completed) finished(id, initial.silent)
                return@withLock Result.success()
            }
            withContext(Dispatchers.IO) {
                ClipGallery.deletePending(resolver, uri)
                db.queuedAgain(id)
            }
        }

        if (!hasConsent(ctx)) {
            withContext(Dispatchers.IO) {
                db.find(id)?.uri?.let { ClipGallery.deletePending(resolver, Uri.parse(it)) }
                db.fail(id, ClipError.UNAVAILABLE)
                File(ctx.cacheDir, "clips/$id").deleteRecursively()
            }
            return@withLock Result.success()
        }

        val active = withContext(Dispatchers.IO) { db.activate(id) }
        if (!active) return@withLock Result.success()
        val dir = File(ctx.cacheDir, "clips/$id")
        var reserved: Uri? = null
        var committed = false
        try {
            channel()
            setForeground(ForegroundInfo(notificationId(id), progressNotification(id, -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
            withContext(Dispatchers.IO) {
                dir.deleteRecursively()
                check(dir.mkdirs())
            }
            // WorkManager owns the foreground notification. Calling
            // NotificationManager.notify on the same ID races its initial
            // foreground update and can regress a real 25% to 0%.
            // Conflate native callback bursts, serialize the suspend updates,
            // and finish the collector before the media publication.
            val fixture = if (BuildConfig.DEBUG) syntheticDownload else null
            val record = if (fixture != null) initial else {
                val canonical = runInterruptible(Dispatchers.IO) { resolvePublicShare(initial.link) }
                val link = (parseSharedClip(canonical) as? LinkResult.Accepted)?.link ?: throw PublicAccessFailure(ClipError.SHARE_LINK)
                val target = withContext(Dispatchers.IO) { db.registerResolved(id,link) } ?: return@withLock Result.success()
                if (target != id) {
                    val existing = withContext(Dispatchers.IO) { db.find(target) }
                    if(existing?.state == ClipState.DONE) postCompletionNotification(ctx,target,existing.silent)
                    return@withLock Result.success()
                }
                initial.copy(link=link)
            }
            val downloaded = coroutineScope {
                val updates = Channel<Int>(Channel.CONFLATED)
                val collector = launch {
                    for (percent in updates) {
                        setForeground(ForegroundInfo(notificationId(id), progressNotification(id, percent),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
                    }
                }
                val progressLock = Any()
                var lastPercent = -1
                var acceptUpdates = true
                fun reportProgress(raw: Int, finished: Boolean = false) {
                    synchronized(progressLock) {
                        if (!acceptUpdates) return
                        val next = nextDisplayProgress(lastPercent, raw, finished) ?: return
                        lastPercent = next
                        db.progress(id, next)
                        updates.trySend(next)
                    }
                }
                try {
                    // Only debug instrumentation can substitute a locally generated fixture.
                    val result = if (fixture != null) fixture(ctx, record, dir) { reportProgress(it) }
                        else ClipEngine.download(ctx, record, dir) { reportProgress(it) }
                    reportProgress(100, finished = true)
                    result
                } finally {
                    synchronized(progressLock) {
                        acceptUpdates = false
                        updates.close()
                    }
                    collector.join()
                }
            }
            coroutineContext.ensureActive()
            val name = galleryName(initial)
            val reservation = withContext(Dispatchers.IO) { ClipGallery.reserve(resolver, name) }
            val destination = reservation.uri
            reserved = destination
            if (!withContext(Dispatchers.IO) { db.publishing(id, destination.toString(), reservation.displayName, downloaded.silent, downloaded.title, downloaded.tracks.durationSeconds, downloaded.tracks.width, downloaded.tracks.height) }) return@withLock Result.success()
            ClipGallery.copy(resolver, destination, downloaded.file)
            coroutineContext.ensureActive()
            committed = withContext(Dispatchers.IO) { db.commit(id, destination.toString()) { ClipGallery.publish(resolver, destination) } }
            if (committed) finished(id, downloaded.silent)
            Result.success()
        } catch (cancelled: CancellationException) {
            ClipEngine.stop(id)
            withContext(NonCancellable + Dispatchers.IO) {
                val uri = reserved
                if (uri != null && ClipGallery.pending(resolver, uri) == false) {
                    committed = db.commit(id, uri.toString()) {}
                } else db.queuedAgain(id)
            }
            throw cancelled
        } catch (failure: Exception) {
            val uri = reserved
            withContext(Dispatchers.IO) {
                if (uri != null && ClipGallery.pending(resolver, uri) == false) {
                    committed = db.commit(id, uri.toString()) {}
                    if (committed) finished(id, db.find(id)?.silent == true)
                } else if (db.fail(id, classifyError(failure))) failed(id, classifyError(failure))
            }
            Result.success()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                if (!committed) reserved?.let { ClipGallery.deletePending(resolver, it) }
                dir.deleteRecursively()
            }
        }
    }

    private fun channel() = ensureDownloadChannel(manager)

    private fun progressNotification(id: String, percent: Int): Notification =
        downloadProgressNotification(ctx, id, percent)

    private fun finished(id: String, silent: Boolean) = postCompletionNotification(ctx, id, silent)

    private fun failed(id: String, error: ClipError) {
        channel()
        val open = PendingIntent.getActivity(ctx, notificationId(id), Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            manager.notify(notificationId(id) xor 0x20000000, NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_download).setContentTitle("Видео не сохранено").setContentText(error.label)
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }

    companion object {
        private val oneDownload = Mutex()
        @Volatile internal var syntheticDownload: (suspend (Context, ClipRecord, File, (Int) -> Unit) -> DownloadedClip)? = null
    }
}
