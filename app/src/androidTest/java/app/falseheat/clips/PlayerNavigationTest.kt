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
    @Test fun physicalHorizontalSwipeUsesFilteredOrderAndRecreationKeepsClip() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val instr=InstrumentationRegistry.getInstrumentation()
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
                val bounds=requireNotNull(instr.uiAutomation.takeScreenshot())
                val w=bounds.width;val h=bounds.height;bounds.recycle()
                fun swipe(left:Boolean) {
                    val x1=if(left) (w*.82).toInt() else (w*.18).toInt()
                    val x2=if(left) (w*.18).toInt() else (w*.82).toInt()
                    val y=(h*.46).toInt()
                    ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand("input swipe $x1 $y $x2 $y 250")).use { it.readBytes() }
                }
                swipe(true);waitId(second)
                scenario.recreate();waitId(second)
                SystemClock.sleep(1200)
                swipe(false);waitId(first)
            }
        } finally {
            rows.forEach { (id,uri) -> cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)} }
            source.delete()
        }
    }
}
