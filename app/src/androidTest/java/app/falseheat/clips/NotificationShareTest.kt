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
import android.graphics.Rect
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityService
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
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
        assertTrue(message, predicate())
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
        val root = instr.uiAutomation.rootInActiveWindow ?: return false
        for (node in root.findAccessibilityNodeInfosByText(text)) {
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
            waitFor("Actual foreground progress did not appear", 35_000) {
                store.all().any { it.link.url == url && it.state == ClipState.ACTIVE && it.progress == 25 } &&
                    manager.activeNotifications.any { it.notification.extras.getInt("android.progress", -1) == 25 }
            }
            val row = store.all().single { it.link.url == url }
            val notice = manager.activeNotifications.single { it.id == notificationProgressId(row.id) && it.notification.extras.getInt("android.progress", -1) == 25 }.notification
            val cancel = requireNotNull(notice.actions?.firstOrNull { it.title.toString() == "Отмена" }?.actionIntent)
            // Execute the actual notification's broadcast action, not an internal cancellation shortcut.
            cancel.send()
            waitFor("Notification cancel did not cancel durable queue") { store.find(row.id)?.state == ClipState.CANCELED }
            assertNull(store.find(row.id)?.uri)
            waitFor("Canceled notification still visible") { manager.activeNotifications.none { it.id == notificationProgressId(row.id) } }
            assertTrue("Canceled clip must not post its own completion", manager.activeNotifications.none { it.id == notificationCompletionId(row.id) })
        } finally {
            saveConsent(context, false)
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
            openNotificationShade()
            try {
                waitFor("Unable to tap actual completed notification title/action") {
                    clickNotificationText("Видео сохранено") || clickNotificationText("Поделиться видео")
                }
                waitFor("Actual Android chooser not visible after user notification tap") { chooserVisible() }
                waitFor("User tap didn't clear pending share") { store.find(requireNotNull(rowId))?.sharePending == false }
            } catch (failure: Throwable) {
                android.util.Log.e("KlipsNotificationTest", "Notification/chooser diagnostics: " + shell("dumpsys activity activities").lineSequence()
                    .filter { it.contains("topResumedActivity") || it.contains("mResumedActivity") }.joinToString(" "))
                captureCandidateScreenshot("notification-debug.png")
                throw failure
            }
            // No outside recipient is selected; dismiss the system share UI only.
            assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        } finally {
            saveConsent(context, false)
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
}
