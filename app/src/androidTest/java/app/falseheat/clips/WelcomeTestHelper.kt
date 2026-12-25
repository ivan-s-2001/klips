package app.falseheat.clips
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.test.core.app.ApplicationProvider
internal fun completeWelcomeIfNeeded(compose:ComposeContentTestRule){
    if(compose.onAllNodesWithTag("welcome-screen").fetchSemanticsNodes().isEmpty())return
    val consent=compose.onNodeWithTag("welcome-rights");consent.performScrollTo()
    if(consent.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]!=ToggleableState.On)consent.performClick()
    compose.onNodeWithTag("welcome-done").performScrollTo().performClick();compose.waitForIdle()
    saveConsent(ApplicationProvider.getApplicationContext<Context>(),false)
}
