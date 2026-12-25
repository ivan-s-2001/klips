package app.falseheat.clips
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
class WelcomeUiTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun welcomeUsesActualPlatformsAndConsentOnceWithHelpReplay(){
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val mode=InstrumentationRegistry.getArguments().getString("designMode","default")
        compose.onNodeWithTag("welcome-screen").assertExists()
        captureCandidateScreenshot("welcome-$mode.png")
        // Browse the visible horizontal shelf before scrolling the enclosing
        // welcome page down to the consent and CTA.
        for(platform in ClipPlatform.entries)compose.onNodeWithText(platform.label,substring=false).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("welcome-done").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("welcome-rights").performScrollTo().assertIsOff()
        compose.onNodeWithTag("welcome-rights").performClick()
        compose.onNodeWithTag("welcome-done").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("welcome-screen").assertDoesNotExist()
        assertTrue(hasConsent(ctx));assertFalse(WelcomePrefs.shouldShow(ctx))
        assertFalse("Welcome cannot ask for notifications",downloadNotificationsAvailable(ctx))
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("welcome-screen").assertDoesNotExist()
        compose.onNodeWithTag("nav-settings").performClick()
        compose.onNodeWithTag("replay-welcome").performScrollTo().performClick()
        compose.onNodeWithTag("welcome-screen").assertExists()
        compose.onNodeWithTag("welcome-rights").assertDoesNotExist()
        for(platform in ClipPlatform.entries)compose.onNodeWithText(platform.label,substring=false).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("welcome-done").performScrollTo().performClick()
        compose.onNodeWithTag("welcome-screen").assertDoesNotExist();assertTrue(hasConsent(ctx));saveConsent(ctx,false)
    }
}
