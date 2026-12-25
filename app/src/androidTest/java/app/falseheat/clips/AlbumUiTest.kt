package app.falseheat.clips

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class AlbumUiTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()

    @Test fun sourceCollectionsCustomAlbumAndProtectedDeletionKeepFiles() {
        completeWelcomeIfNeeded(compose)
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val store=ClipStore.get(ctx)
        val mode=InstrumentationRegistry.getArguments().getString("designMode","default")
        saveConsent(ctx,false)
        val rows=mutableListOf<Pair<String,Uri>>()
        var customId:String?=null
        val file=File.createTempFile("klips-album-ui-", ".mp4",ctx.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input -> file.outputStream().use{input.copyTo(it)} }
        try {
            for(i in 0..1) {
                val url=if(i==0)"https://youtu.be/albumui000$i" else "https://www.instagram.com/share/AlbumUi$i"
                val link=(parseSharedClip(url) as LinkResult.Accepted).link
                val id=store.create(link,Quality.AUTO)
                val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-album-ui-$i.mp4")
                rows+=id to reservation.uri
                assertTrue(store.activate(id));assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тестовое видео $i",1,160,90))
                runBlocking{ClipGallery.copy(ctx.contentResolver,reservation.uri,file)}
                assertTrue(store.commit(id,reservation.uri.toString()){ClipGallery.publish(ctx.contentResolver,reservation.uri)})
            }
            compose.onNodeWithTag("nav-albums").performClick()
            compose.waitUntil(10_000){compose.onAllNodesWithText("YouTube").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("albums-grid").performScrollToNode(hasText("Instagram",substring=false))
            compose.onNodeWithText("Instagram").assertIsDisplayed()
            compose.onNodeWithContentDescription("Создать альбом").performClick()
            compose.onNodeWithTag("album-name").performTextInput("Отпуск")
            compose.onNodeWithText("Создать",substring=false).performClick()
            compose.waitUntil(10_000){store.albums().any{it.name=="Отпуск"}}
            customId=store.albums().single{it.name=="Отпуск"}.id
            compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("Добавить видео в альбом").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithContentDescription("Добавить видео в альбом").performClick()
            compose.onNodeWithText("Тестовое видео 0").performClick()
            compose.onNodeWithText("Готово",substring=false).performClick()
            compose.waitUntil(10_000){store.albumMemberships()[customId!!]?.contains(rows[0].first)==true}
            compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("Тестовое видео 0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            captureCandidateScreenshot("albums-custom-detail-$mode.png")
            compose.onNodeWithContentDescription("Действия с альбомом").performClick()
            compose.onNodeWithText("Переименовать").performClick()
            compose.onNodeWithTag("album-name").performTextReplacement("Поездки")
            compose.onNodeWithText("Сохранить",substring=false).performClick()
            compose.waitUntil(10_000){store.albums().any{it.id==customId&&it.name=="Поездки"}}
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithTag("albums-grid").performScrollToNode(hasTestTag("album-custom/$customId"))
            compose.onNodeWithTag("album-custom/$customId").assertIsDisplayed()
            captureCandidateScreenshot("albums-overview-$mode.png")
            compose.onNodeWithTag("nav-videos").performClick()
            compose.onNodeWithTag("video-${rows[1].first}").performTouchInput { longClick() }
            compose.onNodeWithText("В альбом",substring=false).performClick()
            compose.onNodeWithText("Поездки",substring=false).performClick()
            compose.onNodeWithText("Готово",substring=false).performClick()
            compose.waitUntil(10_000){store.albumMemberships()[customId!!]?.size==2}
            compose.onNodeWithTag("nav-albums").performClick()
            compose.onNodeWithTag("albums-grid").performScrollToNode(hasTestTag("album-custom/$customId"))
            compose.onNodeWithTag("album-custom/$customId").performClick()
            compose.onNodeWithTag("video-${rows[1].first}").performTouchInput { longClick() }
            compose.onNodeWithText("Убрать из альбома").performClick()
            compose.waitUntil(10_000){store.albumMemberships()[customId!!]?.size==1}
            assertEquals(false,ClipGallery.pending(ctx.contentResolver,rows[1].second))
            compose.onNodeWithContentDescription("Действия с альбомом").performClick()
            compose.onNodeWithText("Удалить альбом",substring=false).performClick()
            compose.onNodeWithText("Удалить альбом?").assertExists()
            compose.onNodeWithText("Удалить альбом",substring=false).performClick()
            compose.waitUntil(10_000){store.albums().none{it.id==customId}}
            rows.forEach{(id,uri)->assertNotNull(store.find(id));assertEquals(false,ClipGallery.pending(ctx.contentResolver,uri))}
        }finally{
            customId?.let{store.deleteAlbum(it)}
            rows.forEach{(id,uri)->cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}
            file.delete()
        }
    }
}
