package app.falseheat.clips

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Actual Android UI screenshots, each fixture generated locally and has both tracks.
 * Never grant consent or request remote video. Run with independently configured emulator width/font scale.
 */
class DesignUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun galleryAndFormsInBothThemesAtActualViewport() {
        completeWelcomeIfNeeded(compose)
        val instr = InstrumentationRegistry.getInstrumentation()
        val mode = InstrumentationRegistry.getArguments().getString("designMode", "default")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cfg = context.resources.configuration
        if (mode == "small") {
            assertTrue("Actual 320dp required: ${cfg.screenWidthDp}", cfg.screenWidthDp <= 340)
            assertTrue("Actual large font required: ${cfg.fontScale}", cfg.fontScale >= 1.4f)
        } else {
            assertTrue("Actual normal viewport required: ${cfg.screenWidthDp}", cfg.screenWidthDp >= 360)
            assertTrue(cfg.fontScale <= 1.2f)
        }
        val store = ClipStore.get(context)
        saveConsent(context, false)
        val assets = instr.context.assets
        val names = listOf("coffee" to "Утренний кофе", "road" to "Дорога домой", "lake" to "У озера",
            "window" to "Зимний вечер", "park" to "Прогулка", "city" to "Городские огни")
        val rows = mutableListOf<Pair<String, Uri>>()
        try {
            names.forEachIndexed { index, (file, title) ->
                val source = File.createTempFile("klips-design-", ".mp4", context.cacheDir)
                try {
                    assets.open("gallery/$file.mp4").use { input -> source.outputStream().use { input.copyTo(it) } }
                    assertTrue(hasVideoAndAudio(source))
                    val syntheticUrl = when (index % 4) {
                        0 -> "https://youtu.be/designx" + index.toString().padStart(4,'0')
                        1 -> "https://www.instagram.com/share/DesignFixture$index"
                        2 -> "https://www.tiktok.com/@demo/video/123456789$index"
                        else -> "https://www.facebook.com/reel/123456789$index"
                    }
                    val link = (parseSharedClip(syntheticUrl) as LinkResult.Accepted).link
                    val id = store.create(link, Quality.AUTO)
                    val reservation = ClipGallery.reserve(context.contentResolver, "Klips-design-$file.mp4")
                    rows += id to reservation.uri
                    val (w,h) = when(index%3) { 0 -> 180 to 320; 1 -> 320 to 180; else -> 240 to 240 }
                    assertTrue(store.activate(id))
                    assertTrue(store.publishing(id, reservation.uri.toString(), reservation.displayName, false, title, 2, w, h))
                    runBlocking { ClipGallery.copy(context.contentResolver, reservation.uri, source) }
                    assertTrue(store.commit(id, reservation.uri.toString()) { ClipGallery.publish(context.contentResolver, reservation.uri) })
                } finally { source.delete() }
            }
            compose.waitUntil(25_000) {
                rows.count { (id, _) -> compose.onAllNodesWithTag("thumbnail-$id", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } >= if (mode == "small") 1 else 4
            }
            for ((theme,label) in listOf(ClipTheme.LIGHT to "light", ClipTheme.DARK to "dark")) {
                ThemePrefs.set(context, theme)
                compose.waitForIdle()
                compose.onNodeWithText("Клипс").assertIsDisplayed()
                val action = compose.onNodeWithTag("add-link-action").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val visible = rows.mapNotNull { (id,_) -> compose.onAllNodesWithTag("video-$id", useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() }
                assertTrue(visible.isNotEmpty())
                assertTrue("Primary action must not cover thumbnails", visible.all { it.boundsInRoot.top >= action.bottom })
                assertTrue("At least one validated source icon is visible", ClipPlatform.entries.any { source ->
                    compose.onAllNodesWithContentDescription("Источник: ${source.label}", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                })
                captureCandidateScreenshot("omb-gallery-$mode-$label.png")
            }
            compose.onNodeWithContentDescription("Поиск видео").performClick()
            compose.onNodeWithTag("video-search").assertIsDisplayed()
            compose.onNodeWithContentDescription("Закрыть поиск").performClick()
            compose.onNodeWithContentDescription("Сортировка видео").performClick()
            captureCandidateScreenshot("omb-sort-$mode.png")
            compose.onNodeWithText("Сначала новые").assertIsDisplayed().performClick()
            assertEquals(VideoSort.NEWEST.name, context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getString("video_sort", null))
            compose.onNodeWithContentDescription("Добавить ссылку").performClick()
            compose.onNodeWithTag("link-input").assertIsDisplayed()
            captureCandidateScreenshot("omb-add-$mode.png")
            compose.onNodeWithContentDescription("Закрыть добавление ссылки").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("nav-settings").performClick()
            compose.onNodeWithText("Светлая").assertIsDisplayed().performClick()
            compose.waitForIdle()
            assertEquals(ClipTheme.LIGHT, ThemePrefs.flow(context).value)
            captureCandidateScreenshot("omb-settings-$mode.png")
        } finally {
            ThemePrefs.set(context, ClipTheme.SYSTEM)
            rows.forEach { (id,uri) ->
                cleanupTestMedia(context.contentResolver,uri)
                store.find(id)?.let { if (!it.state.terminal) store.cancel(id); store.forget(id) }
            }
        }
    }
}
