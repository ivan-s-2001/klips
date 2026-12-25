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
    /** For this exact visible action, fall back to a real tap inside its
     * reported bounds if a Compose accessibility action is unavailable. */
    private fun tapVisibleCancel(): Boolean {
        if(!top().contains("app.falseheat.clips.ShareActivity"))return false
        if(clickText("Отменить загрузку"))return true
        val ui=instr.uiAutomation
        val nodes=(listOfNotNull(ui.rootInActiveWindow)+ui.windows.mapNotNull{it.root})
            .flatMap{it.findAccessibilityNodeInfosByText("Отменить загрузку")}
        val node=nodes.firstOrNull{it.isVisibleToUser&&(it.text?.toString()=="Отменить загрузку"||it.contentDescription?.toString()=="Отменить загрузку")}
        if(node!=null){
            val rect=android.graphics.Rect().also{node.getBoundsInScreen(it)}
            if(!rect.isEmpty){shell("input tap ${rect.centerX()} ${rect.centerY()}");return true}
        }
        // UIAutomator can return no windows while the synthetic source app
        // controls the task. Use the actual Compose layout's measured button
        // bounds from the visible Activity, then a real physical input tap.
        var measured:androidx.compose.ui.geometry.Rect?=null
        instr.runOnMainSync {
            val current=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                .filterIsInstance<ShareActivity>().singleOrNull()
            if(current!=null&&current.hasWindowFocus())measured=current.cancelButtonBoundsForTest
        }
        val actual=measured
        if(actual!=null&&actual.width>0&&actual.height>0){
            shell("input tap ${actual.center.x.toInt()} ${actual.center.y.toInt()}")
            return true
        }
        // Actual device hierarchy fallback; never guess button coordinates.
        shell("uiautomator dump /sdcard/klips-cancel-ui.xml")
        val xml=shell("cat /sdcard/klips-cancel-ui.xml")
        val element=Regex("<node[^>]*text=\"Отменить загрузку\"[^>]*>").find(xml)?.value?:return false
        val bounds=Regex("bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"").find(element)?.groupValues?:return false
        val (left,top,right,bottom)=bounds.drop(1).map{it.toInt()}
        if(right<=left||bottom<=top)return false
        shell("input tap ${(left+right)/2} ${(top+bottom)/2}")
        return true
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
                val original=AtomicReference<ShareActivity>()
                val diagnostics=AtomicReference<String>("not-resumed")
                scenario.onActivity { assertFalse(it.isFinishing);original.set(it) }
                assertEquals(id,activeRow().id)
                // Physical configuration change, not a harness lifecycle stop.
                shell("wm user-rotation lock 1")
                // A translucent Activity inherits the opaque source task orientation.
                // Some Android 15 devices correctly do not rotate this window.
                // If physical rotation is not delivered, explicitly recreate the
                // real Activity and assert the current UUID/chooser survives.
                val deadline=android.os.SystemClock.elapsedRealtime()+5000
                var changed=false
                while(android.os.SystemClock.elapsedRealtime()<deadline&&!changed){
                    scenario.onActivity { changed=it!==original.get() }
                    if(!changed)android.os.SystemClock.sleep(100)
                }
                if(!changed){
                    scenario.onActivity{assertTrue(it.hasWindowFocus());assertFalse(it.isFinishing)}
                    println("ROTATION_PROOF source orientation inherited; actual ActivityScenario recreation")
                    scenario.recreate()
                } else println("ROTATION_PROOF physical window configuration changed")
                scenario.onActivity{assertNotSame(original.get(),it);diagnostics.set(it.shareVisibilityForTest())}
                assertEquals(id,activeRow().id)
                assertEquals(1,store.all().count{it.link.url==url})
                scenario.onActivity { diagnostics.set(it.shareVisibilityForTest()) }
                gate.complete(Unit)
                try { waitFor("Recreated foreground flow did not open exactly one chooser; before completion=${diagnostics.get()}") { chooserVisible() } }
                catch(t:Throwable) {
                    runCatching { scenario.onActivity { diagnostics.set(it.shareVisibilityForTest()) } }
                    captureCandidateScreenshot("auto-rotation-failure.png")
                    throw AssertionError("Rotation share visibility after result=${diagnostics.get()}; windows="+shell("dumpsys window windows").lineSequence().filter{it.contains("mCurrentFocus")||it.contains("mFocusedApp")}.joinToString(" "),t)
                }
                waitFor("Claim must be durable") { store.find(id)?.sharePending==false }
                assertFalse(store.claimPendingShare(id))
                assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                waitFor("Chooser still visible after Back") {!chooserVisible()}
                assertFalse(requireNotNull(store.find(id)).sharePending)
            }
        } finally { shell("wm user-rotation lock 0");cleanup(gate) }
    }
    @Test fun visibleCancelDoesNotPublishMediaOrChooser() {
        val gate=startFixture()
        try {
            openSource("app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}")
            val row=activeRow()
            try {
                waitFor("Visible cancel action is not accessible") { tapVisibleCancel() }
            } catch(t:Throwable) {
                captureCandidateScreenshot("auto-cancel-failure.png")
                shell("uiautomator dump /sdcard/klips-cancel-ui.xml")
                throw AssertionError("Actual cancel hierarchy: "+shell("cat /sdcard/klips-cancel-ui.xml").take(12000),t)
            }
            waitFor("Visible cancellation did not reach durable queue") {store.find(row.id)?.state==ClipState.CANCELED}
            assertNull(store.find(row.id)?.uri)
            assertFalse(chooserVisible())
            assertTrue(manager.activeNotifications.none { it.id==completionId(row.id) })
        } finally { cleanup(gate) }
    }
}
