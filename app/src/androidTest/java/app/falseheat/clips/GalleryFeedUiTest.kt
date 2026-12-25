package app.falseheat.clips
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class GalleryFeedUiTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun feedHasPendingTileDateJumpSelectionAndNoQueueTab(){
        completeWelcomeIfNeeded(compose)
        val context=ApplicationProvider.getApplicationContext<Context>()
        val store=ClipStore.get(context)
        saveConsent(context,false)
        val file=File.createTempFile("klips-feed-",".mp4",context.cacheDir)
        val saved=mutableListOf<Pair<String,Uri>>()
        var pending:String?=null
        try{
            InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use{input->file.outputStream().use{input.copyTo(it)}}
            (listOf("https://youtu.be/feedtest001","https://www.instagram.com/reel/FeedFixture002/")+(3..18).map{"https://youtu.be/feedtest"+it.toString().padStart(3,'0')}).forEachIndexed{i,url->
                val link=(parseSharedClip(url) as LinkResult.Accepted).link
                val id=store.create(link,Quality.AUTO)
                val reservation=ClipGallery.reserve(context.contentResolver,"Klips-feed-$i.mp4")
                saved+=id to reservation.uri
                assertTrue(store.activate(id));assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тест $i",1,160,90))
                runBlocking{ClipGallery.copy(context.contentResolver,reservation.uri,file)}
                assertTrue(store.commit(id,reservation.uri.toString()){ClipGallery.publish(context.contentResolver,reservation.uri)})
                if(i==0)store.writableDatabase.execSQL("UPDATE clips SET activity_at=? WHERE id=?",arrayOf<Any>(Instant.parse("2025-01-03T12:00:00Z").toEpochMilli(),id))
            }
            val pendingId=store.create((parseSharedClip("https://www.tiktok.com/@demo/video/9876543210") as LinkResult.Accepted).link,Quality.AUTO)
            pending=pendingId
            assertTrue(store.activate(pendingId));store.progress(pendingId,25)
            compose.waitUntil(15000){compose.onAllNodesWithTag("video-$pending").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("nav-queue").assertDoesNotExist()
            compose.onNodeWithText("Доступно обновление").assertDoesNotExist()
            compose.onNodeWithText("25%").assertExists()
            assertTrue(compose.onAllNodesWithTag("video-${saved.first().first}").fetchSemanticsNodes().isEmpty())
            captureCandidateScreenshot("gallery-inline-progress.png")
            compose.onNodeWithText("Годы").performClick()
            compose.onNodeWithText("Перейти к году").assertIsDisplayed()
            compose.onNodeWithText("2025").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("video-${saved.first().first}").assertIsDisplayed()
            captureCandidateScreenshot("gallery-date-jump.png")
            compose.onNodeWithText("Выбрать").performClick()
            compose.onNodeWithTag("video-${saved.first().first}").performClick()
            compose.onNodeWithText("Выбрано: 1").assertExists()
            compose.onNodeWithText("Удалить").performClick()
            compose.onNodeWithText("Удалить выбранные видео?").assertExists()
            compose.onNodeWithText("Отмена").performClick()
            assertEquals(ClipState.DONE,store.find(saved.first().first)?.state)
            captureCandidateScreenshot("gallery-selection.png")
            compose.onNodeWithText("Готово").performClick()
            compose.onNodeWithText("Все").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("video-$pending").performClick()
            compose.onNodeWithText("Отменить загрузку").performClick()
            compose.waitUntil(10000){store.find(pendingId)?.state==ClipState.CANCELED}
            compose.waitUntil(10000){compose.onAllNodesWithTag("video-$pending").fetchSemanticsNodes().isEmpty()}
        }finally{
            pending?.let{key->store.find(key)?.let{if(!it.state.terminal)store.cancel(key);store.forget(key)}}
            saved.forEach{(id,uri)->cleanupTestMedia(context.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}
            file.delete()
        }
    }
}
