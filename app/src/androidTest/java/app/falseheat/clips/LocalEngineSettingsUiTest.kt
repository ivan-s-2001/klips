package app.falseheat.clips
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LocalEngineSettingsUiTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun localEngineHasNoServerControlAndPlatformShelfRemains(){
        completeWelcomeIfNeeded(compose)
        val context=ApplicationProvider.getApplicationContext<Context>()
        val endpoint=requireNotNull(CobaltEndpoint.parse("https://owner.example.test/"))
        assertTrue(CobaltPrefs.save(context,endpoint,true))
        val old=CobaltPrefs.configured(context)
        try{
            compose.onNodeWithTag("nav-settings").performClick()
            compose.onNodeWithText("Локальный движок · сервер не требуется").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Поддерживаемые платформы").performScrollTo().assertIsDisplayed()
            compose.onAllNodesWithText("Cobalt",substring=true).assertCountEquals(0)
            assertEquals(old,CobaltPrefs.configured(context))
            captureCandidateScreenshot("local-settings-"+InstrumentationRegistry.getArguments().getString("designMode","default")+".png")
        }finally{CobaltPrefs.disable(context)}
    }
}
