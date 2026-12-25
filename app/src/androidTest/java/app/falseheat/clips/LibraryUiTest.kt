package app.falseheat.clips

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollTo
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
        completeWelcomeIfNeeded(compose)
        compose.onNodeWithText("Клипс").assertExists()
        compose.onNodeWithContentDescription("Добавить ссылку").performClick()
        compose.onNodeWithTag("link-input").assertExists()
        captureCandidateScreenshot("add-link.png")
    }

    @Test fun galleryShowsActualFixtureWithSearchAndProtectedDelete() {
        completeWelcomeIfNeeded(compose)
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
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Тестовый ролик", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Тестовый ролик", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("0:01").assertExists()
            captureCandidateScreenshot("gallery-single.png")
            compose.onNodeWithContentDescription("Поиск видео").performClick()
            compose.onNodeWithTag("video-search").performTextInput("несуществующий")
            compose.onNodeWithText("Ничего не найдено.").assertExists()
            compose.onNodeWithText("Очистить").performClick()
            compose.onNodeWithContentDescription("Закрыть поиск").performClick()
            compose.onNodeWithTag("video-$id").performTouchInput { longClick() }
            compose.onNodeWithText("Удалить").performClick()
            compose.onNodeWithText("Удалить видео?").assertExists()
            compose.onNodeWithText("Отмена").performClick()
            assertEquals(false, ClipGallery.pending(context.contentResolver, uri))
            compose.onNodeWithTag("video-$id").performTouchInput { longClick() }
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
    @Test fun deniedNotificationShowsUnsentBackgroundClipUntilUserOpensChooser() {
        completeWelcomeIfNeeded(compose)
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse("Clean emulator should not grant notification permission before user authorization", downloadNotificationsAvailable(context))
        val store = ClipStore.get(context)
        saveConsent(context, false)
        val source = File.createTempFile("klips-background-", ".mp4", context.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        val link = (parseSharedClip("https://youtu.be/abcd1234efg") as LinkResult.Accepted).link
        val id = store.create(link, Quality.AUTO, sharePending = true)
        val reservation = ClipGallery.reserve(context.contentResolver, "Klips-Background.mp4")
        try {
            assertTrue(store.activate(id))
            assertTrue(store.publishing(id, reservation.uri.toString(), reservation.displayName, false, "Фоновый ролик", 1, 160, 90))
            runBlocking { ClipGallery.copy(context.contentResolver, reservation.uri, source) }
            assertTrue(store.commit(id, reservation.uri.toString()) { ClipGallery.publish(context.contentResolver, reservation.uri) })
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Готово к отправке").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("pending-share-$id").assertExists()
            assertTrue(requireNotNull(store.find(id)).sharePending) // no automatic background Activity
            compose.onNodeWithTag("pending-share-$id").performClick()
            val until = System.currentTimeMillis() + 10_000
            while (store.find(id)?.sharePending == true && System.currentTimeMillis() < until) Thread.sleep(100)
            assertFalse(requireNotNull(store.find(id)).sharePending)
            // Do not select any external target. Close the system chooser only.
            val shell = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(shell).use { it.readBytes() }
            compose.waitForIdle()
        } finally {
            cleanupTestMedia(context.contentResolver, reservation.uri)
            store.find(id)?.let { if (!it.state.terminal) store.cancel(id); store.forget(id) }
            source.delete()
        }
    }

    @Test fun settingsShowsOpenSourceLicenseText() {
        completeWelcomeIfNeeded(compose)
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithText("Лицензии открытого ПО").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Лицензия Клипса").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Лицензия Клипса").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("GNU GENERAL PUBLIC LICENSE", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("GNU GENERAL PUBLIC LICENSE", substring = true).assertExists()
        compose.onNodeWithText("Назад").performClick()
        compose.onNodeWithText("Закрыть").performClick()
    }

    private data class VisualFixture(val file: String, val title: String, val width: Int, val height: Int, val duration: Int)

    @Test fun galleryVisualFixtureDisplaysRealFramesAtSeveralAspectRatios() {
        completeWelcomeIfNeeded(compose)
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ClipStore.get(context)
        saveConsent(context, false)
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val fixtures = listOf(
            VisualFixture("coffee", "Утренний кофе", 180, 320, 2),
            VisualFixture("road", "Дорога домой", 320, 180, 3),
            VisualFixture("lake", "У озера", 240, 240, 2),
            VisualFixture("window", "Зимний вечер", 180, 320, 2),
            VisualFixture("park", "Прогулка", 320, 180, 3),
            VisualFixture("city", "Городские огни", 240, 240, 2),
        )
        val rows = mutableListOf<Pair<String, android.net.Uri>>()
        try {
            fixtures.forEachIndexed { index, fixture ->
                val source = File.createTempFile("klips-visual-", ".mp4", context.cacheDir)
                try {
                    assets.open("gallery/${fixture.file}.mp4").use { input -> source.outputStream().use { input.copyTo(it) } }
                    assertTrue(hasVideoAndAudio(source))
                    // Synthetic fixture rows never enter WorkManager or a network extractor.
                    val link = (parseSharedClip("https://youtu.be/fixture" + index.toString().padStart(4, '0')) as LinkResult.Accepted).link
                    val id = store.create(link, Quality.AUTO)
                    val reservation = ClipGallery.reserve(context.contentResolver, "Klips-visual-${fixture.file}.mp4")
                    rows += id to reservation.uri
                    assertTrue(store.activate(id))
                    assertTrue(store.publishing(id, reservation.uri.toString(), reservation.displayName, false,
                        fixture.title, fixture.duration, fixture.width, fixture.height))
                    runBlocking { ClipGallery.copy(context.contentResolver, reservation.uri, source) }
                    assertTrue(store.commit(id, reservation.uri.toString()) { ClipGallery.publish(context.contentResolver, reservation.uri) })
                } finally { source.delete() }
            }
            // Only thumbnails with a real Bitmap are tagged, never the placeholder play icon.
            compose.waitUntil(25_000) {
                rows.count { (id, _) -> compose.onAllNodesWithTag("thumbnail-$id", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty() } >= 4
            }
            assertEquals(6, store.all().count { row -> rows.any { it.first == row.id } && row.state == ClipState.DONE })
            captureCandidateScreenshot("gallery.png")
        } finally {
            rows.forEach { (id, uri) ->
                cleanupTestMedia(context.contentResolver, uri)
                store.find(id)?.let { if (!it.state.terminal) store.cancel(id); store.forget(id) }
            }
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
