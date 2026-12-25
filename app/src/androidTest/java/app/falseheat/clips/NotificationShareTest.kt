package app.falseheat.clips

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.accessibilityservice.AccessibilityServiceInfo
import java.util.concurrent.atomic.AtomicReference
import android.graphics.Rect
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityService
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Run separately on a disposable Android emulator with POST_NOTIFICATIONS
 * granted before instrumentation. Synthetic fixture only; no external media.
 */
@RunWith(AndroidJUnit4::class)
class NotificationShareTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val store = ClipStore.get(context)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val url = "https://www.instagram.com/share/ExampleToken9"

    private fun waitFor(message: String, timeout: Long = 20_000, predicate: () -> Boolean) {
        val limit = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < limit) {
            if (predicate()) return
            SystemClock.sleep(100)
        }
        if (!predicate()) {
            diagnostics(message)
            fail(message)
        }
    }

    private fun workStates(id: String) = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork("clip:$id").get(3, TimeUnit.SECONDS)

    private fun diagnostics(stage: String) {
        val rows = store.all().filter { it.link.url == url }
        val state = rows.joinToString(";") { row ->
            val work = runCatching { workStates(row.id).joinToString(",") { "${it.id}:${it.state}:attempts=${it.runAttemptCount}" } }.getOrElse { it.javaClass.simpleName }
            "${row.id}:${row.state}:${row.progress}:${row.error}:sharePending=${row.sharePending}:WorkInfo=$work"
        }
        val notices = manager.activeNotifications.joinToString(";") {
            "${it.id}:${it.notification.extras.getCharSequence("android.title")}:${it.notification.extras.getInt("android.progress", -1)}"
        }
        val jobs = shell("dumpsys jobscheduler").lineSequence().filter {
            it.contains(context.packageName) || rows.any { row -> it.contains(row.id) }
        }.take(30).joinToString(" | ")
        val top = shell("dumpsys activity activities").lineSequence().filter { it.contains("topResumedActivity") }.joinToString(" ")
        android.util.Log.e("KlipsNotificationTest", "$stage rows=[$state] notices=[$notices] top=[$top] jobs=[$jobs]")
    }

    private fun awaitTerminalWork(id: String) {
        waitFor("WorkManager still running after terminal durable row", 20_000) {
            val work = workStates(id)
            work.isNotEmpty() && work.all { it.state.isFinished }
        }
        waitFor("Terminal job retains progress notification") { manager.activeNotifications.none { it.id == notificationProgressId(id) } }
        diagnostics("TERMINAL_WORK_VERIFIED")
    }

    private fun sourceShare() {
        val action = "app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}"
        val returned = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == action) returned.countDown()
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
        try {
            context.startActivity(Intent().setComponent(ComponentName("app.falseheat.clips.receiver",
                "app.falseheat.clips.receiver.SendLinkActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("responseAction", action).putExtra("targetPackage", context.packageName))
            assertTrue("No-display share must immediately return to the independent source", returned.await(12, TimeUnit.SECONDS))
        } finally { context.unregisterReceiver(receiver) }
    }

    private fun notificationProgressId(id: String) = (id.hashCode() and 0x7fffffff).coerceAtLeast(1)
    private fun notificationCompletionId(id: String) = notificationProgressId(id) xor 0x20000000

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }

    /** Tap a real visible SystemUI notification row, including when Android
     * collapses the action text; a title row uses the same content PendingIntent. */
    private fun clickNotificationText(text: String): Boolean {
        val ui = instr.uiAutomation
        val info = ui.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo = info
        val roots = listOfNotNull(ui.rootInActiveWindow) + ui.windows.mapNotNull { it.root }
        for (node in roots.flatMap { it.findAccessibilityNodeInfosByText(text) }) {
            if (!node.isVisibleToUser) continue
            var current: AccessibilityNodeInfo? = node
            repeat(6) {
                val n = current ?: return@repeat
                if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                current = n.parent
            }
            // Some SystemUI title TextViews are not accessibility-clickable,
            // although their visible screen bounds lie inside a clickable row.
            val bounds = Rect().also(node::getBoundsInScreen)
            if (!bounds.isEmpty) {
                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                down.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                up.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try {
                    if (instr.uiAutomation.injectInputEvent(down, true) && instr.uiAutomation.injectInputEvent(up, true)) return true
                } finally { down.recycle(); up.recycle() }
            }
        }
        return false
    }

    private fun openNotificationShade() {
        assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS))
        shell("cmd statusbar expand-notifications")
    }

    /** Pixel fallback is limited to this disposable, API35 pixel_2 fixture.
     * Failure artifact proves the exact action bounds (1080x1920, x178..500,
     * y1022..1052), while the active accessibility root was launcher.
     * Confirm the fixture's notification is the sole Klips notification;
     * confirm focused SystemUI and the exact device dimensions before tapping.
     */
    private fun tapVerifiedNotificationAction(id: String): Boolean {
        if (clickNotificationText("Поделиться видео") || clickNotificationText("Видео сохранено")) return true
        assertEquals(listOf(notificationCompletionId(id)), manager.activeNotifications.map { it.id })
        val windows = shell("dumpsys window")
        if (windows.lineSequence().none { it.contains("mCurrentFocus") && (it.contains("com.android.systemui") || it.contains("NotificationShade")) }) return false
        val bitmap = instr.uiAutomation.takeScreenshot() ?: return false
        try {
            if (bitmap.width != 1080 || bitmap.height != 1920) return false
            // Require the real visible notification row beneath the four quick tiles.
            // These are the screenshot-confirmed light row/background and dark tiles,
            // not a hard-coded click on a hidden app element.
            val row = bitmap.getPixel(600, 1036)
            val outside = bitmap.getPixel(600, 400)
            if (android.graphics.Color.red(row) < 190 || android.graphics.Color.red(outside) > 100) return false
        } finally { bitmap.recycle() }
        shell("input tap 340 1036")
        return true
    }

    private fun chooserVisible(): Boolean {
        val top = shell("dumpsys activity activities").lineSequence().filter {
            it.contains("topResumedActivity") || it.contains("mResumedActivity")
        }.joinToString(" ")
        return top.contains("ChooserActivity") || top.contains("com.android.intentresolver")
    }

    @Test fun quickShareCancelNotificationStopsActiveQueue() {
        assertTrue("Grant notification permission only in this isolated emulator run", downloadNotificationsAvailable(context))
        assertTrue(BuildConfig.DEBUG)
        saveConsent(context, false)
        IncomingSharePrefs.set(context, IncomingShareMode.BACKGROUND)
        assertTrue(store.all().none { it.link.url == url })
        val releaseWorker = CompletableDeferred<Unit>()
        ClipWorker.syntheticDownload = { _, record, dir, progress ->
            assertEquals(url, record.link.url)
            val out = File(dir, "synthetic.mp4")
            instr.context.assets.open("test-tone.mp4").use { input -> out.outputStream().use { input.copyTo(it) } }
            progress(25)
            releaseWorker.await()
            DownloadedClip(out, false, "Локальный тест отмены", VideoTracks(true, 1, 160, 90))
        }
        try {
            saveConsent(context, true)
            sourceShare()
            try {
                waitFor("Actual foreground progress did not appear", 35_000) {
                    store.all().any { it.link.url == url && it.state == ClipState.ACTIVE && it.progress == 25 } &&
                        manager.activeNotifications.any { it.notification.extras.getInt("android.progress", -1) == 25 }
                }
            } catch (failure: AssertionError) {
                // Quota/OS-delayed scheduling is NOT an active cancel pass.
                // Additionally prove the real queued-notification action if that is the actual state.
                val queued = store.all().singleOrNull { it.link.url == url && it.state == ClipState.QUEUED }
                if (queued != null) {
                    val notice = manager.activeNotifications.single { it.id == notificationProgressId(queued.id) }.notification
                    requireNotNull(notice.actions?.firstOrNull { it.title.toString() == "Отмена" }?.actionIntent).send()
                    waitFor("Queued cancel did not cancel durable queue") { store.find(queued.id)?.state == ClipState.CANCELED }
                    assertNull(store.find(queued.id)?.uri)
                    awaitTerminalWork(queued.id)
                    android.util.Log.e("KlipsNotificationTest", "QUEUED_CANCEL_VERIFIED_NOT_ACTIVE")
                }
                throw failure
            }
            val row = store.all().single { it.link.url == url }
            diagnostics("ACTIVE_CANCEL_START")
            val notice = manager.activeNotifications.single { it.id == notificationProgressId(row.id) && it.notification.extras.getInt("android.progress", -1) == 25 }.notification
            val cancel = requireNotNull(notice.actions?.firstOrNull { it.title.toString() == "Отмена" }?.actionIntent)
            // Execute the actual notification's broadcast action, not an internal cancellation shortcut.
            cancel.send()
            waitFor("Notification cancel did not cancel durable queue") { store.find(row.id)?.state == ClipState.CANCELED }
            assertNull(store.find(row.id)?.uri)
            waitFor("Canceled notification still visible") { manager.activeNotifications.none { it.id == notificationProgressId(row.id) } }
            assertTrue("Canceled clip must not post its own completion", manager.activeNotifications.none { it.id == notificationCompletionId(row.id) })
            awaitTerminalWork(row.id)
        } finally {
            saveConsent(context, false)
            IncomingSharePrefs.set(context, IncomingShareMode.IMMEDIATE)
            store.all().filter { it.link.url == url }.forEach { row ->
                if (!row.state.terminal) ClipQueue.cancel(context, row.id)
                manager.cancel(notificationProgressId(row.id)); manager.cancel(notificationCompletionId(row.id))
                row.uri?.let { cleanupTestMedia(context.contentResolver, Uri.parse(it)) }
                store.find(row.id)?.let { if (it.state.terminal) store.forget(it.id) }
            }
            releaseWorker.complete(Unit)
            ClipWorker.syntheticDownload = null
        }
    }

    @Test fun quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser() {
        assertTrue("Grant notification permission only in this isolated emulator run", downloadNotificationsAvailable(context))
        assertTrue("Instrumentation fixture must NEVER run inside release", BuildConfig.DEBUG)
        saveConsent(context, false)
        IncomingSharePrefs.set(context, IncomingShareMode.BACKGROUND)
        val existing = store.all().filter { it.link.url == url }
        assertTrue("Use fresh disposable test data", existing.isEmpty())
        val releaseWorker = CompletableDeferred<Unit>()
        var rowId: String? = null
        ClipWorker.syntheticDownload = { _, record, dir, progress ->
            assertEquals(url, record.link.url) // never request a real external video
            val out = File(dir, "synthetic.mp4")
            instr.context.assets.open("test-tone.mp4").use { input -> out.outputStream().use { input.copyTo(it) } }
            assertTrue(hasVideoAndAudio(out))
            progress(40)
            releaseWorker.await()
            DownloadedClip(out, false, "Локальный тест", VideoTracks(true, 1, 160, 90))
        }
        try {
            saveConsent(context, true)
            sourceShare()
            waitFor("WorkManager didn't start and post foreground progress", 35_000) {
                store.all().any { it.link.url == url && it.state == ClipState.ACTIVE && it.progress == 40 } &&
                    manager.activeNotifications.any { it.notification.extras.getInt("android.progress", -1) == 40 }
            }
            rowId = store.all().single { it.link.url == url }.id
            sourceShare()
            assertEquals("Repeated shares must deduplicate active clip", rowId, store.all().single { it.link.url == url }.id)
            releaseWorker.complete(Unit)
            waitFor("Download didn't finish and post user-action notification", 35_000) {
                store.find(requireNotNull(rowId))?.state == ClipState.DONE &&
                    manager.activeNotifications.any { it.notification.extras.getCharSequence("android.title")?.toString() == "Видео сохранено" }
            }
            val row = requireNotNull(store.find(requireNotNull(rowId)))
            assertTrue(row.sharePending)
            val notification = manager.activeNotifications.single { it.id == notificationCompletionId(row.id) }.notification
            val pending = requireNotNull(notification.contentIntent)
            if (Build.VERSION.SDK_INT >= 31) assertTrue("Notification must target an Activity directly", pending.isActivity)
            assertNotNull(notification.actions?.firstOrNull { it.title.toString() == "Поделиться видео" })
            // Worker posts completion before finally/foreground bookkeeping is done.
            // Wait before opening SystemUI so the physical target is not shifted by
            // WorkManager's transient internal foreground notification.
            awaitTerminalWork(row.id)
            waitFor("WorkManager still posting a transient internal notification") {
                manager.activeNotifications.map { it.id } == listOf(notificationCompletionId(row.id))
            }
            val actualResponse = "app.falseheat.clips.receiver.RESULT.NOTIFICATION"
            val received = AtomicReference<Intent?>()
            val delivered = CountDownLatch(1)
            val response = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == actualResponse) { received.set(intent); delivered.countDown() }
                }
            }
            ContextCompat.registerReceiver(context, response, IntentFilter(actualResponse), ContextCompat.RECEIVER_EXPORTED)
            try {
                openNotificationShade()
                SystemClock.sleep(1200)
                waitFor("Unable to tap actual completed notification title/action") {
                    tapVerifiedNotificationAction(row.id)
                }
                waitFor("Actual Android chooser not visible after user notification tap") { chooserVisible() }
                waitFor("User tap didn't clear pending share") { store.find(requireNotNull(rowId))?.sharePending == false }
                waitFor("Actual chooser cannot select independent test receiver") {
                    clickNotificationText("Klips test receiver")
                }
                assertTrue("Independent receiver did not consume actual notification chooser payload", delivered.await(15, TimeUnit.SECONDS))
                val result = requireNotNull(received.get())
                assertNotEquals(android.os.Process.myUid(), result.getIntExtra("receiverUid", -1))
                assertEquals(row.uri, result.getStringExtra("uri"))
                assertTrue(result.getStringExtra("error"), result.getBooleanExtra("granted", false))
                assertTrue("Actual notification receiver did not read video", result.getBooleanExtra("video", false))
                assertTrue("Actual notification receiver did not read audio", result.getBooleanExtra("audio", false))
                awaitTerminalWork(row.id)
                diagnostics("COMPLETED_REAL_RECEIVER")
            } catch (failure: Throwable) {
                android.util.Log.e("KlipsNotificationTest", "Notification/chooser diagnostics: " + shell("dumpsys activity activities").lineSequence()
                    .filter { it.contains("topResumedActivity") || it.contains("mResumedActivity") }.joinToString(" "))
                captureCandidateScreenshot("notification-debug.png")
                throw failure
            } finally { context.unregisterReceiver(response) }
        } finally {
            saveConsent(context, false)
            IncomingSharePrefs.set(context, IncomingShareMode.IMMEDIATE)
            store.all().filter { it.link.url == url }.forEach { row ->
                if (!row.state.terminal) ClipQueue.cancel(context, row.id)
                manager.cancel(notificationProgressId(row.id)); manager.cancel(notificationCompletionId(row.id))
                row.uri?.let { cleanupTestMedia(context.contentResolver, Uri.parse(it)) }
                store.find(row.id)?.let { if (it.state.terminal) store.forget(it.id) }
            }
            releaseWorker.complete(Unit)
            ClipWorker.syntheticDownload = null
        }
    }
    /** Same process and same URL, deliberately completed-share then new active-cancel.
     * Each subcase also runs in its own fresh instrumentation process.
     */
    @Test fun quickShareCompletionThenCancelSequence() {
        quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser()
        quickShareCancelNotificationStopsActiveQueue()
    }
}
