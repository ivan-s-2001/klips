package app.falseheat.clips
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
class CobaltSettingsUiTest{
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun noPublicDefaultAndExplicitOwnerEndpointChoice(){
        completeWelcomeIfNeeded(compose);val ctx=ApplicationProvider.getApplicationContext<Context>()
        assertNull(CobaltPrefs.selected(ctx))
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithTag("cobalt-configure").performScrollTo().performClick()
        val field=compose.onNodeWithTag("cobalt-endpoint")
        val consent=compose.onNodeWithTag("cobalt-authorized")
        field.performScrollTo().performTextInput("https://api.cobalt.tools/")
        field.performImeAction()
        consent.performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Подключить").assertIsNotEnabled()
        field.performScrollTo().performTextReplacement("https://owner.example.test/")
        field.assertTextContains("https://owner.example.test/")
        field.performImeAction()
        consent.performScrollTo().assertIsOn()
        compose.waitForIdle()
        compose.onNodeWithText("Подключить").assertIsEnabled().performClick()
        assertEquals("https://owner.example.test/",CobaltPrefs.selected(ctx)?.value)
        compose.onNodeWithText("Свой Cobalt").assertExists();captureCandidateScreenshot("cobalt-settings-"+androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("designMode","default")+".png")
        compose.onNodeWithTag("cobalt-configure").performClick()
        compose.onNodeWithText("Встроенный",substring=false).performClick()
        assertNull(CobaltPrefs.selected(ctx))
    }
}
