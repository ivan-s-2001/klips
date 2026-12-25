package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.VideoView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** No service/network/media acquisition: only the bundled, generated A/V fixture.
 * Gestures use actual Android input/semantics and the rate is read from the real
 * prepared MediaPlayer, not the displayed setting. */
@RunWith(AndroidJUnit4::class)
class PlayerControlsTest {
    @Test fun physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val instr=InstrumentationRegistry.getInstrumentation()
        val mode=InstrumentationRegistry.getArguments().getString("designMode","default")
        val store=ClipStore.get(ctx)
        saveConsent(ctx,false)
        val prefs=ctx.getSharedPreferences("player",Context.MODE_PRIVATE)
        val oldSpeed=prefs.getFloat("speed",1f)
        val oldMute=prefs.getBoolean("muted",false)
        val hadSpeed=prefs.contains("speed")
        val hadMute=prefs.contains("muted")
        prefs.edit().putFloat("speed",1f).putBoolean("muted",false).commit()
        val records=mutableListOf<Pair<String,Uri>>()
        val source=File.createTempFile("klips-controls-", ".mp4",ctx.cacheDir)
        instr.context.assets.open("test-tone.mp4").use { input -> source.outputStream().use { input.copyTo(it) } }
        try {
            for(i in 0..1) {
                val link=(parseSharedClip("https://youtu.be/reelctrl00$i") as LinkResult.Accepted).link
                val id=store.create(link,Quality.AUTO)
                val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-controls-$i.mp4")
                records+=id to reservation.uri
                assertTrue(store.activate(id))
                assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тест управления $i",1,160,90))
                runBlocking { ClipGallery.copy(ctx.contentResolver,reservation.uri,source) }
                assertTrue(store.commit(id,reservation.uri.toString()) { ClipGallery.publish(ctx.contentResolver,reservation.uri) })
                SystemClock.sleep(10)
            }
            val first=records.last().first
            val second=records.first().first
            // Isolate the two generated records in a deterministic actual viewer filter.
            val query="Тест управления"
            assertEquals(listOf(first,second),filteredGalleryVideos(store.all(),query,VideoSort.NEWEST,GalleryFilter.ALL).map{it.id})
            ActivityScenario.launch<PlayerActivity>(Intent(ctx,PlayerActivity::class.java).putExtra("id",first)
                .putExtra("query",query).putExtra("sort",VideoSort.NEWEST.name)).use { scenario ->
                val ui=instr.uiAutomation
                ui.serviceInfo=ui.serviceInfo.apply {
                    flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                }

                fun shell(command:String) {
                    ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes() }
                }
                // Android's findAccessibilityNodeInfosByText is not guaranteed
                // to index content descriptions of merged Compose controls.
                // Traverse actual visible platform nodes instead, then use their
                // real bounds for physical input (no direct callbacks/test bypass).
                fun nodeTree():List<AccessibilityNodeInfo> {
                    val result=mutableListOf<AccessibilityNodeInfo>()
                    fun visit(node:AccessibilityNodeInfo,depth:Int){
                        if(depth>40||result.size>=3000)return
                        result+=node
                        for(i in 0 until node.childCount)node.getChild(i)?.let{visit(it,depth+1)}
                    }
                    (listOfNotNull(ui.rootInActiveWindow)+ui.windows.mapNotNull{it.root}).forEach{visit(it,0)}
                    return result
                }
                fun nodes(label:String):List<AccessibilityNodeInfo> = nodeTree().filter{
                    it.isVisibleToUser&&(it.text?.toString()?.contains(label)==true||it.contentDescription?.toString()?.contains(label)==true)
                }
                fun find(label:String):AccessibilityNodeInfo {
                    val deadline=SystemClock.elapsedRealtime()+6000
                    while(SystemClock.elapsedRealtime()<deadline){
                        nodes(label).firstOrNull {
                            it.text?.toString()==label || it.contentDescription?.toString()?.contains(label)==true
                        }?.let{return it}
                        SystemClock.sleep(100)
                    }
                    captureCandidateScreenshot("reels-controls-$mode-find-failure.png")
                    val visible=nodeTree().filter{it.isVisibleToUser}.take(60).joinToString(" | "){node->
                        val bounds=Rect().also{node.getBoundsInScreen(it)}
                        "text=${node.text}, desc=${node.contentDescription}, bounds=$bounds, clickable=${node.isClickable}"
                    }
                    error("Visible Android accessibility node not found: $label; nodes=$visible")
                }
                fun tap(label:String) {
                    val rect=Rect().also { find(label).getBoundsInScreen(it) }
                    assertFalse("Empty bounds for $label",rect.isEmpty)
                    shell("input tap ${rect.centerX()} ${rect.centerY()}")
                    SystemClock.sleep(150)
                }
                fun waitState(label:String, predicate:(PlayerActivity)->Boolean) {
                    val deadline=SystemClock.elapsedRealtime()+12_000
                    while(SystemClock.elapsedRealtime()<deadline){
                        var done=false
                        runCatching { scenario.onActivity { done=predicate(it) } }
                        if(done)return
                        SystemClock.sleep(100)
                    }
                    var state=""
                    runCatching{scenario.onActivity{state=it.playbackStateForTest()}}
                    captureCandidateScreenshot("reels-controls-$mode-failure.png")
                    fail("$label: $state")
                }
                fun waitRate(rate:Float) = waitState("Expected actual playback rate $rate") {
                    it.activeVideoView?.isPlaying==true && it.actualPlaybackSpeed?.let { actual -> abs(actual-rate)<.05f }==true
                }
                // A device-level rotation lock alone is not proof: Android can
                // still choose the portrait configuration. Explicitly request a
                // real landscape Activity for this viewport and assert resources.
                if(mode=="landscape") {
                    scenario.onActivity { it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                    waitState("Actual landscape configuration before controls"){it.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
                }
                // First-use Android immersive confirmation covers the real touch surface.
                val promptDeadline=SystemClock.elapsedRealtime()+6000
                while(SystemClock.elapsedRealtime()<promptDeadline){
                    nodes("Got it").firstOrNull()?.let { button ->
                        val rect=Rect().also{button.getBoundsInScreen(it)}
                        assertFalse(rect.isEmpty)
                        shell("input tap ${rect.centerX()} ${rect.centerY()}")
                        SystemClock.sleep(500)
                    }
                    if(nodes("Got it").isEmpty()&&nodes("Viewing full screen").isEmpty()) SystemClock.sleep(200)
                    else SystemClock.sleep(150)
                }
                assertTrue(nodes("Got it").isEmpty()&&nodes("Viewing full screen").isEmpty())
                var w=0;var h=0
                fun dimensions(){
                    val shot=requireNotNull(ui.takeScreenshot())
                    w=shot.width;h=shot.height;shot.recycle()
                }
                dimensions()
                assertEquals("Actual viewport geometry: ${w}x$h",mode=="landscape",w>h)
                waitState("Initial clip") { it.currentClipId==first }
                waitRate(1f)
                tap("Скорость воспроизведения")
                tap("1,5×")
                waitRate(1.5f)
                assertEquals(1.5f,prefs.getFloat("speed",0f),.001f)

                fun sendTouch(action:Int,down:Long,x:Float,y:Float){
                    val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
                    event.source=InputDevice.SOURCE_TOUCHSCREEN
                    try { assertTrue("Android injectInputEvent $action",ui.injectInputEvent(event,true)) }
                    finally { event.recycle() }
                }
                fun hold(side:Float,releaseAction:Int){
                    val x=w*side;val y=h*.48f
                    val down=SystemClock.uptimeMillis()
                    sendTouch(MotionEvent.ACTION_DOWN,down,x,y)
                    try {
                        waitRate(2f)
                        if(side<.5f)captureCandidateScreenshot("reels-controls-$mode-boost.png")
                    } finally { sendTouch(releaseAction,down,x,y) }
                    waitRate(1.5f)
                    assertEquals(1.5f,prefs.getFloat("speed",0f),.001f)
                }
                hold(.18f,MotionEvent.ACTION_UP)
                hold(.82f,MotionEvent.ACTION_CANCEL)
                tap("Выключить звук")
                // MediaPlayer has no volume getter; this is the confirmed successful
                // setVolume application, not an acoustic/microphone assertion.
                waitState("Mute applied to prepared player"){ it.appliedMuteForTest==true }
                assertTrue(prefs.getBoolean("muted",false))

                // Stop playback first and use the actual accessible slider action.
                // The fixture is short, so compare to the closest-frame tolerance.
                shell("input tap ${w/2} ${h/2}")
                waitState("Tap paused decoder"){ it.activeVideoView?.isPlaying==false }
                val scrub=find("Перемотка видео")
                val progressAction=AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS
                assertTrue("Slider exposes Android ACTION_SET_PROGRESS",scrub.actionList.any{it.id==progressAction.id})
                val seek=Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,.8f) }
                assertTrue("Accessible seek action",scrub.performAction(progressAction.id,seek))
                waitState("Actual seek while paused") {
                    val view=it.activeVideoView
                    val duration=view?.duration ?: 0
                    view!=null && duration>0 && !view.isPlaying &&
                        abs((view.currentPosition.toFloat()/duration)-.8f)<.27f
                }
                // Real horizontal drag on the same visible slider, not an
                // internal seek method. It must not page vertically or resume.
                val scrubBounds=Rect().also{find("Перемотка видео").getBoundsInScreen(it)}
                assertFalse(scrubBounds.isEmpty)
                val fromX=scrubBounds.left+(scrubBounds.width()*.78f).toInt()
                val toX=scrubBounds.left+(scrubBounds.width()*.25f).toInt()
                shell("input swipe $fromX ${scrubBounds.centerY()} $toX ${scrubBounds.centerY()} 250")
                waitState("Physical scrub seeks actual paused decoder without paging") {
                    val view=it.activeVideoView
                    val duration=view?.duration?:0
                    it.currentClipId==first&&view!=null&&duration>0&&!view.isPlaying&&
                        abs((view.currentPosition.toFloat()/duration)-.25f)<.25f
                }
                captureCandidateScreenshot("reels-controls-$mode-paused-seek.png")
                shell("input tap ${w/2} ${h/2}")
                waitRate(1.5f)
                var previous:VideoView?=null
                scenario.onActivity { previous=it.activeVideoView }
                // The new footer is taller than the former navigation-only viewer.
                // Measure the actual header/footer before dragging, especially at
                // 1.5x font and landscape. Never begin a page drag on the scrubber.
                val header=Rect().also{find("Скорость воспроизведения").getBoundsInScreen(it)}
                val footerTitle=nodeTree().firstOrNull{it.isVisibleToUser&&it.text?.toString()=="Тест управления 1"}
                val footer=Rect().also{requireNotNull(footerTitle){"Visible actual title missing"}.getBoundsInScreen(it)}
                val freshScrub=Rect().also{find("Перемотка видео").getBoundsInScreen(it)}
                val top=header.bottom+12
                val bottom=minOf(footer.top,freshScrub.top)-16
                val distance=bottom-top
                assertTrue("Safe video gesture area header=$header footer=$footer scrub=$freshScrub viewport=${w}x$h",distance>h*.25f)
                val x=(w*.45f).toInt()
                // Compose's default slow-drag snap threshold is half the page.
                // The actual 1920x1080 landscape measured safe region is
                // 609px; use the complete safe region rather than shrinking
                // it below the 540px threshold. No programmatic page jump.
                val margin=if(mode=="landscape")0 else (distance*.08f).toInt()
                val y1=bottom-margin
                val y2=top+margin
                if(mode=="landscape")assertTrue("Drag exceeds half page including touch slop",y1-y2>h*.53f)
                android.util.Log.i("KlipsControls","Physical page drag first=$first second=$second from=$x,$y1 to=$x,$y2 header=$header footer=$footer scrub=$freshScrub")
                shell("input swipe $x $y1 $x $y2 180")
                waitState("Vertical swipe chooses next recorded clip") { it.currentClipId==second }
                waitRate(1.5f)
                waitState("Mute applied before new decoder plays"){ it.appliedMuteForTest==true }
                assertFalse("Old decoder is not playing",previous?.isPlaying==true)

                // Recreate in every viewport. On the standard run, additionally
                // exercise real portrait-to-landscape resource reconfiguration.
                scenario.onActivity { previous=it.activeVideoView }
                scenario.recreate()
                waitState("Recreation preserves clip and mute"){ it.currentClipId==second && it.appliedMuteForTest==true }
                if(mode=="landscape")waitState("Landscape recreation retains actual orientation"){it.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
                waitRate(1.5f)
                assertFalse("Recreated decoder did not leave older one playing",previous?.isPlaying==true)
                if(mode=="default"){
                    var orientation=Configuration.ORIENTATION_UNDEFINED
                    scenario.onActivity {
                        orientation=it.resources.configuration.orientation
                        previous=it.activeVideoView
                        it.requestedOrientation=if(orientation==Configuration.ORIENTATION_LANDSCAPE)
                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }
                    val expected=if(orientation==Configuration.ORIENTATION_LANDSCAPE)Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
                    waitState("Actual configuration rotated") { it.resources.configuration.orientation==expected && it.currentClipId==second }
                    waitRate(1.5f)
                    waitState("Rotation retains mute"){ it.appliedMuteForTest==true }
                    assertFalse("Rotated decoder did not leave older one playing",previous?.isPlaying==true)
                    dimensions()
                    assertEquals("Actual rotated viewport ${w}x$h",expected==Configuration.ORIENTATION_LANDSCAPE,w>h)
                    captureCandidateScreenshot("reels-controls-rotated.png")
                    scenario.onActivity { it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
                    waitState("Initial viewport restored") { it.resources.configuration.orientation==orientation && it.currentClipId==second }
                    waitRate(1.5f)
                }
                tap("Включить звук")
                waitState("Sound restored on active decoder"){ it.appliedMuteForTest==false }
                assertFalse(prefs.getBoolean("muted",true))
                captureCandidateScreenshot("reels-controls-$mode.png")
            }
        } finally {
            records.forEach { (id,uri) -> cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)} }
            source.delete()
            prefs.edit().apply {
                if(hadSpeed)putFloat("speed",oldSpeed)else remove("speed")
                if(hadMute)putBoolean("muted",oldMute)else remove("muted")
            }.commit()
        }
    }
}
