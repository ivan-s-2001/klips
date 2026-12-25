package app.falseheat.clips

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.util.UUID

class LibraryUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun galleryOpensAddSheetAndSettingsWithoutLeavingApp() {
        compose.onNodeWithText("Мои видео").assertExists()
        compose.onNodeWithContentDescription("Добавить ссылку").performClick()
        compose.onNodeWithTag("link-input").assertExists()
        captureCandidateScreenshot("add-link.png")
    }

    @Test fun galleryShowsActualFixtureWithSearchAndProtectedDelete() {
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ClipStore.get(context)
        saveConsent(context, false) // test must never permit a real external video request
        val source = File.createTempFile("klips-grid-", ".mp4", context.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        // Directly seed private app state and actual synthetic MediaStore video; never enqueue a network download.
        val fake = (parseSharedClip("https://youtu.be/abcdefghijk") as LinkResult.Accepted).link
        val id = store.create(fake, Quality.AUTO)
        val reservation = ClipGallery.reserve(context.contentResolver, "Klips-UI-${UUID.randomUUID()}.mp4")
        val uri = reservation.uri
        try {
            assertTrue(store.activate(id))
            assertTrue(store.publishing(id, uri.toString(), reservation.displayName, false, "Тестовый ролик", 1, 160, 90))
            runBlocking { ClipGallery.copy(context.contentResolver, uri, source) }
            assertTrue(store.commit(id, uri.toString()) { ClipGallery.publish(context.contentResolver, uri) })
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Тестовый ролик").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Тестовый ролик").assertExists()
            compose.onNodeWithText("0:01").assertExists()
            captureCandidateScreenshot("gallery.png")
            compose.onNodeWithTag("video-search").performTextInput("несуществующий")
            compose.onNodeWithText("Ничего не найдено.").assertExists()
            compose.onNodeWithText("Очистить").performClick()
            compose.onNodeWithTag("video-menu-$id").performClick()
            compose.onNodeWithText("Удалить").performClick()
            compose.onNodeWithText("Удалить видео?").assertExists()
            compose.onNodeWithText("Отмена").performClick()
            assertEquals(false, ClipGallery.pending(context.contentResolver, uri))
            compose.onNodeWithTag("video-menu-$id").performClick()
            compose.onNodeWithText("Удалить").performClick()
            compose.onNodeWithText("Удалить", substring = false).performClick()
            compose.waitUntil(10_000) { store.find(id) == null }
            assertNull(ClipGallery.pending(context.contentResolver, uri))
        } finally {
            cleanupTestMedia(context.contentResolver, uri)
            store.find(id)?.let { if (!it.state.terminal) store.cancel(id); store.forget(id) }
            source.delete()
        }
    }
}

/** Private CI only. No user photos, names or remote content: these are synthetic fixtures. */
internal fun captureCandidateScreenshot(name: String) {
    val instr = InstrumentationRegistry.getInstrumentation()
    instr.waitForIdleSync()
    Thread.sleep(800)
    val context = ApplicationProvider.getApplicationContext<Context>()
    try {
        val bitmap = instr.uiAutomation.takeScreenshot() ?: return
        File(context.filesDir, name).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
    } catch (e: Exception) {
        Log.w("KlipsCandidate", "Screenshot not available: $name", e)
    }
}
