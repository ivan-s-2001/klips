package app.falseheat.clips

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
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
import java.util.concurrent.atomic.AtomicReference

/** Synthetic local audio/video only. Actual notification and foreground chooser
 * routing is exercised on an API35 disposable Android emulator. */
@RunWith(AndroidJUnit4::class)
class AutoShareTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val store = ClipStore.get(context)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val url = "https://www.instagram.com/share/ExampleToken9"
    private val link = (parseSharedClip(url) as LinkResult.Accepted).link

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }
    private fun top(): String = shell("dumpsys activity activities").lineSequence().filter {
        it.contains("topResumedActivity") || it.contains("mResumedActivity")
    }.joinToString(" ")
    private fun chooserVisible() = top().let { it.contains("ChooserActivity") || it.contains("com.android.intentresolver") }
    private fun waitFor(message: String, timeout: Long = 25_000, predicate: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + timeout
        while(SystemClock.elapsedRealtime() < until) {
            if(predicate()) return
            SystemClock.sleep(100)
        }
        val state = store.all().filter { it.link.url == url }.map { "${it.id}:${it.state}:${it.progress}:${it.error}:pending=${it.sharePending}" }
        assertTrue("$message rows=$state top=${top()}", predicate())
    }
    private fun clickText(text: String): Boolean {
        val ui = instr.uiAutomation
        val info = ui.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo = info
        val nodes = (listOfNotNull(ui.rootInActiveWindow) + ui.windows.mapNotNull { it.root })
            .flatMap { it.findAccessibilityNodeInfosByText(text) }
        for(node in nodes) {
            if(!node.isVisibleToUser) continue
            var candidate: AccessibilityNodeInfo? = node
            repeat(6) {
                val n = candidate ?: return@repeat
                if(n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                candidate = n.parent
            }
        }
        return false
    }
    private fun notificationId(id: String) = (id.hashCode() and 0x7fffffff).coerceAtLeast(1)
    private fun completionId(id: String) = notificationId(id) xor 0x20000000

    private fun startFixture(): CompletableDeferred<Unit> {
        assertTrue(BuildConfig.DEBUG)
        assertTrue(downloadNotificationsAvailable(context))
        assertTrue(store.all().none { it.link.url == url })
        saveConsent(context,true)
        IncomingSharePrefs.set(context,IncomingShareMode.IMMEDIATE)
        val gate = CompletableDeferred<Unit>()
        ClipWorker.syntheticDownload = { _,row,dir,progress ->
            assertEquals(url,row.link.url)
            val out=File(dir,"synthetic.mp4")
            instr.context.assets.open("test-tone.mp4").use { input -> out.outputStream().use { input.copyTo(it) } }
            assertTrue(hasVideoAndAudio(out))
            progress(45)
            gate.await()
            DownloadedClip(out,false,"Локальный тест автоотправки",VideoTracks(true,1,160,90))
        }
        return gate
    }
    private fun cleanup(gate: CompletableDeferred<Unit>) {
        saveConsent(context,false)
        store.all().filter { it.link.url == url }.forEach { row ->
            if(!row.state.terminal) ClipQueue.cancel(context,row.id)
            manager.cancel(notificationId(row.id));manager.cancel(completionId(row.id))
            row.uri?.let { cleanupTestMedia(context.contentResolver,Uri.parse(it)) }
            store.find(row.id)?.let { if(it.state.terminal) store.forget(it.id) }
        }
        gate.complete(Unit)
        ClipWorker.syntheticDownload=null
    }
    private fun openSource(action: String) {
        context.startActivity(Intent().setComponent(ComponentName("app.falseheat.clips.receiver","app.falseheat.clips.receiver.SendLinkActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("responseAction",action).putExtra("targetPackage",context.packageName))
    }
    private fun activeRow(): ClipRecord {
        waitFor("Visible share did not start a real local worker",35_000) {
            top().contains("app.falseheat.clips.ShareActivity") &&
                store.all().any { it.link.url==url && it.state==ClipState.ACTIVE && it.progress==45 }
        }
        return store.all().single { it.link.url==url }
    }
    @Test fun foregroundAutomaticallySharesExactlyOnceAndReturnsToSource() {
        val gate=startFixture()
        val backAction="app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}"
        val mediaAction="app.falseheat.clips.receiver.RESULT.NOTIFICATION"
        val back=CountDownLatch(1)
        val received=CountDownLatch(1)
        val result=AtomicReference<Intent?>()
        val receiver=object: BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when(intent.action) {
                    backAction -> back.countDown()
                    mediaAction -> { result.set(intent); received.countDown() }
                }
            }
        }
        ContextCompat.registerReceiver(context,receiver,IntentFilter().apply{addAction(backAction);addAction(mediaAction)},ContextCompat.RECEIVER_EXPORTED)
        try {
            openSource(backAction)
            val row=activeRow()
            assertEquals(1L,back.count)
            assertTrue(store.find(row.id)!!.sharePending)
            captureCandidateScreenshot("auto-share-progress.png")
            gate.complete(Unit)
            waitFor("Foreground chooser did not open itself") { chooserVisible() }
            waitFor("Durable automatic claim did not clear pending") { store.find(row.id)?.sharePending==false }
            val uri=requireNotNull(store.find(row.id)?.uri)
            waitFor("Actual Android chooser test receiver not selectable") { clickText("Klips test receiver") }
            assertTrue(received.await(15,TimeUnit.SECONDS))
            val actual=requireNotNull(result.get())
            assertNotEquals(android.os.Process.myUid(),actual.getIntExtra("receiverUid",-1))
            assertEquals(uri,actual.getStringExtra("uri"))
            assertTrue(actual.getStringExtra("error"),actual.getBooleanExtra("granted",false))
            assertTrue(actual.getBooleanExtra("video",false));assertTrue(actual.getBooleanExtra("audio",false))
            assertTrue("Source did not resume after chooser/recipient",back.await(12,TimeUnit.SECONDS))
            assertFalse("Consumed row cannot claim again",store.claimPendingShare(row.id))
            waitFor("Stale completion notification remains") { manager.activeNotifications.none { it.id==completionId(row.id) } }
            assertFalse(chooserVisible())
        } finally { context.unregisterReceiver(receiver);cleanup(gate) }
    }
    @Test fun leavingVisibleFlowNeverOpensChooserFromBackground() {
        val gate=startFixture()
        try {
            openSource("app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}")
            val row=activeRow()
            assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            waitFor("Source share Activity did not leave foreground") { !top().contains("app.falseheat.clips.ShareActivity") }
            gate.complete(Unit)
            waitFor("Background result not saved with pending user action",35_000) {
                store.find(row.id)?.let { it.state==ClipState.DONE && it.sharePending } == true &&
                    manager.activeNotifications.any { it.id==completionId(row.id) }
            }
            SystemClock.sleep(1200)
            assertFalse("Automatic chooser must never appear after user left",chooserVisible())
            assertTrue(requireNotNull(store.find(row.id)).sharePending)
        } finally { cleanup(gate) }
    }
    @Test fun activityRecreationKeepsSameQueuedClipAndOneChooser() {
        val gate=startFixture()
        val id=store.create(link,Quality.AUTO,sharePending=true)
        try {
            val intent=Intent(context,ShareActivity::class.java).putExtra("queued_id",id)
            ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
                scenario.onActivity { assertFalse(it.isFinishing) }
                assertEquals(id,activeRow().id)
                scenario.recreate()
                assertEquals(id,activeRow().id)
                assertEquals(1,store.all().count{it.link.url==url})
                gate.complete(Unit)
                waitFor("Recreated foreground flow did not open exactly one chooser") { chooserVisible() }
                waitFor("Claim must be durable") { store.find(id)?.sharePending==false }
                assertFalse(store.claimPendingShare(id))
                assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                waitFor("Chooser still visible after Back") {!chooserVisible()}
                assertFalse(requireNotNull(store.find(id)).sharePending)
            }
        } finally { cleanup(gate) }
    }
    @Test fun visibleCancelDoesNotPublishMediaOrChooser() {
        val gate=startFixture()
        try {
            openSource("app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}")
            val row=activeRow()
            waitFor("Visible cancel action is not accessible") { clickText("Отмена") }
            waitFor("Visible cancellation did not reach durable queue") {store.find(row.id)?.state==ClipState.CANCELED}
            assertNull(store.find(row.id)?.uri)
            assertFalse(chooserVisible())
            assertTrue(manager.activeNotifications.none { it.id==completionId(row.id) })
        } finally { cleanup(gate) }
    }
}
