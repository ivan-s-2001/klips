package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlayerNavigationTest {
    @Test fun physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val instr=InstrumentationRegistry.getInstrumentation()
        val mode=InstrumentationRegistry.getArguments().getString("designMode","default")
        val store=ClipStore.get(ctx)
        saveConsent(ctx,false)
        val rows=mutableListOf<Pair<String,android.net.Uri>>()
        val source=File.createTempFile("klips-player-", ".mp4",ctx.cacheDir)
        instr.context.assets.open("test-tone.mp4").use { input -> source.outputStream().use { input.copyTo(it) } }
        try {
            for(i in 0..2) {
                val url=if(i==1) "https://www.instagram.com/share/PlayerTest$i"
                    else "https://youtu.be/playerx000$i"
                val link=(parseSharedClip(url) as LinkResult.Accepted).link
                val id=store.create(link,Quality.AUTO)
                val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-player-$i.mp4")
                rows+=id to reservation.uri
                assertTrue(store.activate(id))
                assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тест $i",1,160,90))
                runBlocking { ClipGallery.copy(ctx.contentResolver,reservation.uri,source) }
                assertTrue(store.commit(id,reservation.uri.toString()) { ClipGallery.publish(ctx.contentResolver,reservation.uri) })
                SystemClock.sleep(10)
            }
            val first=rows[2].first
            val second=rows[0].first // Instagram in between must be skipped by YouTube filter
            val intent=Intent(ctx,PlayerActivity::class.java).putExtra("id",first).putExtra("sort",VideoSort.NEWEST.name)
                .putExtra("filter",GalleryFilter.YOUTUBE.name)
            ActivityScenario.launch<PlayerActivity>(intent).use { scenario ->
                fun waitId(expected:String) {
                    var current:String?=null
                    val deadline=SystemClock.elapsedRealtime()+15_000
                    while(SystemClock.elapsedRealtime()<deadline) {
                        scenario.onActivity { current=it.currentClipId }
                        if(current==expected)return
                        SystemClock.sleep(100)
                    }
                    assertEquals(expected,current)
                }
                waitId(first)
                SystemClock.sleep(1200)
                val ui=instr.uiAutomation
                ui.serviceInfo=ui.serviceInfo.apply {
                    flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                }
                fun nodes(text:String)= (listOfNotNull(ui.rootInActiveWindow)+ui.windows.mapNotNull{it.root})
                    .flatMap{it.findAccessibilityNodeInfosByText(text)}.filter{it.isVisibleToUser}
                // Android's genuine first-use immersive confirmation overlays
                // the viewer. Dismiss its visible action before screenshots/taps.
                val promptDeadline=SystemClock.elapsedRealtime()+6000
                while(SystemClock.elapsedRealtime()<promptDeadline) {
                    val button=nodes("Got it").firstOrNull()
                    if(button!=null){
                        val rect=android.graphics.Rect().also{button.getBoundsInScreen(it)}
                        assertFalse("Immersive confirmation action has empty bounds",rect.isEmpty)
                        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("input tap ${rect.centerX()} ${rect.centerY()}")).use{it.readBytes()}
                        SystemClock.sleep(700)
                        break
                    }
                    if(nodes("Viewing full screen").isEmpty()&&nodes("Got it").isEmpty()){
                        SystemClock.sleep(300)
                    }else SystemClock.sleep(150)
                }
                assertTrue("Android immersive confirmation still visible",nodes("Viewing full screen").isEmpty()&&nodes("Got it").isEmpty())
                val bounds=requireNotNull(instr.uiAutomation.takeScreenshot())
                val w=bounds.width;val h=bounds.height;bounds.recycle()
                fun waitPlaying(expected:Boolean) {
                    var actual = !expected
                    val deadline=SystemClock.elapsedRealtime()+12_000
                    while(SystemClock.elapsedRealtime()<deadline) {
                        scenario.onActivity { actual=it.activeVideoView?.isPlaying == true }
                        if(actual==expected)return
                        SystemClock.sleep(100)
                    }
                    var state=""
                    scenario.onActivity { state=it.playbackStateForTest() }
                    captureCandidateScreenshot("reels-$mode-playback-failure.png")
                    assertEquals("Playback state after physical gesture: $state",expected,actual)
                }
                fun shell(command:String) {
                    ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
                }
                fun swipe(up:Boolean) {
                    val y1=if(up) (h*.76).toInt() else (h*.24).toInt()
                    val y2=if(up) (h*.24).toInt() else (h*.76).toInt()
                    val x=(w*.45).toInt()
                    shell("input swipe $x $y1 $x $y2 300")
                }
                waitPlaying(true) // actual local looping video
                captureCandidateScreenshot("reels-$mode.png")
                shell("input tap ${w/2} ${h/2}");waitPlaying(false)
                shell("input tap ${w/2} ${h/2}");waitPlaying(true)
                var previous: android.widget.VideoView?=null
                scenario.onActivity { previous=it.activeVideoView }
                swipe(true);waitId(second);waitPlaying(true)
                assertFalse("Previous player must be stopped; no audio overlap",previous?.isPlaying==true)
                scenario.recreate();waitId(second);waitPlaying(true)
                swipe(false);waitId(first);waitPlaying(true)
            }
        } finally {
            rows.forEach { (id,uri) -> cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)} }
            source.delete()
        }
    }
}
