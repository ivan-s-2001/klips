package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class ClipLinkTest {
    private fun accepted(text: String) = (parseSharedClip(text) as LinkResult.Accepted).link
    private fun rejected(text: String) = parseSharedClip(text) as LinkResult.Rejected

    @Test fun shareTextAndCanonicalization() {
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", accepted("Смотри https://www.youtube.com/shorts/abcdefghijk?si=x&utm_source=share").url)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", accepted("https://www.youtube.com/watch?v=abcdefghijk&list=PL123").url)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", accepted("https://youtu.be/abcdefghijk).").url)
        assertEquals("https://www.instagram.com/reel/AbcDe_123/", accepted("https://www.instagram.com/reel/AbcDe_123/?igsh=abc").url)
        assertEquals(ClipPlatform.TIKTOK, accepted("https://vm.tiktok.com/AbC123/").platform)
        assertEquals(ClipPlatform.FACEBOOK, accepted("https://www.facebook.com/reel/123456789").platform)
    }

    @Test fun rejectsNonVideoAndSpoofedInputs() {
        listOf("", "http://youtu.be/abcdefghijk", "https://youtube.com.evil.example/watch?v=abcdefghijk",
            "https://youtube.com@evil.example/watch?v=abcdefghijk", "https://music.youtube.com/watch?v=abcdefghijk",
            "https://youtube.com/playlist?list=foo", "https://youtube.com/live/abcdefghijk", "https://www.instagram.com/account/",
            "https://localhost/video.mp4", "file:///sdcard/video.mp4", "https://youtube.com:8080/watch?v=abcdefghijk",
            "https://youtube.com/watch?v=abcdefghijk&v=123456789ab", "https://www.tiktok.com/@abc"
        ).forEach { assertTrue(it, parseSharedClip(it) is LinkResult.Rejected) }
    }

    @Test fun rejectsMultipleDistinctLinks() {
        assertEquals(LinkFailure.MULTIPLE, rejected("https://youtu.be/abcdefghijk https://youtu.be/123456789ab").reason)
        assertEquals(ClipPlatform.YOUTUBE, accepted("https://youtu.be/abcdefghijk https://youtu.be/abcdefghijk").platform)
    }

    @Test fun fixedOptionsDoNotAllowAccessOverridesOrAudioOnly() {
        val all = Quality.entries.flatMap { formatOptions(it) }
        val keys = all.map { it.first }
        assertFalse(keys.any { it.contains("cookies") || it.contains("password") || it.contains("geo-bypass") || it.contains("unplayable") || it == "--extract-audio" })
        assertTrue(keys.contains("--no-playlist"))
        assertTrue(keys.contains("--remux-video"))
        assertEquals("res:720,vcodec:h264,acodec:aac", formatOptions(Quality.HD).first { it.first == "--format-sort" }.second)
    }
}
