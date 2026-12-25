package app.falseheat.clips
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
@RunWith(AndroidJUnit4::class)
class WelcomeInboundTest {
    @Test fun firstExternalSharePreservesUrlAndOnlyRequiresDownloadConsent(){
        val ctx=ApplicationProvider.getApplicationContext<Context>();val instr=InstrumentationRegistry.getInstrumentation()
        assertFalse(hasConsent(ctx));assertTrue(ClipStore.get(ctx).all().isEmpty())
        ctx.startActivity(Intent().setComponent(ComponentName("app.falseheat.clips.receiver","app.falseheat.clips.receiver.SendLinkActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("responseAction","app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}").putExtra("targetPackage",ctx.packageName))
        var share:ShareActivity?=null
        val deadline=SystemClock.elapsedRealtime()+10_000
        while(SystemClock.elapsedRealtime()<deadline){
            instr.runOnMainSync{share=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<ShareActivity>().singleOrNull()}
            if(share!=null)break
            SystemClock.sleep(100)
        }
        assertNotNull(share)
        instr.runOnMainSync{
            val activity=requireNotNull(share);assertFalse(activity.isFinishing)
            val text=activity.intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            assertEquals("https://www.instagram.com/share/ExampleToken9",(parseSharedClip(text) as LinkResult.Accepted).link.url)
            assertNull(activity.intent.getStringExtra("queued_id"))
        }
        assertFalse(hasConsent(ctx));assertTrue(ClipStore.get(ctx).all().isEmpty())
        captureCandidateScreenshot("welcome-first-inbound.png")
        assertTrue(instr.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
    }
}
