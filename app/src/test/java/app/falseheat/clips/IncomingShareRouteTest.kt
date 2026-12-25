package app.falseheat.clips

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class IncomingShareRouteTest {
    private val url = "https://www.instagram.com/share/ExampleToken9"
    @Test fun defaultsForegroundChoiceAndNeverBackgroundWithoutNotificationPermission() {
        for (consent in listOf(false,true)) for (notifications in listOf(false,true)) {
            assertEquals(if(consent) IncomingShareRoute.VISIBLE_AUTO else IncomingShareRoute.MANUAL,
                incomingShareRoute(Intent.ACTION_SEND,"text/plain",url,consent,notifications,IncomingShareMode.IMMEDIATE))
            assertEquals(if(consent&&notifications) IncomingShareRoute.BACKGROUND else IncomingShareRoute.MANUAL,
                incomingShareRoute(Intent.ACTION_SEND,"text/plain",url,consent,notifications,IncomingShareMode.BACKGROUND))
        }
    }
    @Test fun invalidForeignOrMultipleLinksNeverAutoQueue() {
        for(mode in IncomingShareMode.entries) {
            for(text in listOf("", "https://example.com/abc", "$url https://youtu.be/abcdefghijk")) {
                assertEquals(IncomingShareRoute.MANUAL,incomingShareRoute(Intent.ACTION_SEND,"text/plain",text,true,true,mode))
            }
            assertEquals(IncomingShareRoute.MANUAL,incomingShareRoute(Intent.ACTION_VIEW,"text/plain",url,true,true,mode))
            assertEquals(IncomingShareRoute.MANUAL,incomingShareRoute(Intent.ACTION_SEND,"video/mp4",url,true,true,mode))
        }
    }
    @Test fun neverOpenAutomaticallyWhenAnyForegroundConditionIsMissing() {
        assertTrue(canAutoOpenShare(true,true,true,true,true,true,false))
        for(index in 0..6) {
            val conditions = booleanArrayOf(true,true,true,true,true,true,false)
            conditions[index] = !conditions[index]
            assertFalse(canAutoOpenShare(conditions[0],conditions[1],conditions[2],conditions[3],
                conditions[4],conditions[5],conditions[6]))
        }
    }
}
