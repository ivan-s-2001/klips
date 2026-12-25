package app.falseheat.clips

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test

class QuickShareRoutingTest {
    @Test fun onlyExplicitTextShareWithConsentAndNotificationsQueues() {
        val link = "https://www.youtube.com/shorts/abcdefghijk?si=test"
        val accepted = quickShareLink(Intent.ACTION_SEND, "text/plain", link, true, true)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", accepted?.url)
        assertNull(quickShareLink(Intent.ACTION_SEND, "text/plain", link, false, true))
        assertNull(quickShareLink(Intent.ACTION_SEND, "text/plain", link, true, false))
        assertNull(quickShareLink(Intent.ACTION_VIEW, "text/plain", link, true, true))
        assertNull(quickShareLink(Intent.ACTION_SEND, "video/mp4", link, true, true))
        assertNull(quickShareLink(Intent.ACTION_SEND, "text/plain", "https://example.com/video", true, true))
        assertNull(quickShareLink(Intent.ACTION_SEND, "text/plain", null, true, true))
        assertNull(quickShareLink(Intent.ACTION_SEND, "text/plain", "https://youtu.be/abcdefghijk https://youtu.be/zbcdefghijk", true, true))
    }
}
