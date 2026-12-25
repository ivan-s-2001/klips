package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class SourceBadgeTest {
    @Test fun resolvesOnlyActualSupportedSourceDomains() {
        val fixtures = listOf(
            ClipLink("https://youtu.be/abcdefghijk", ClipPlatform.YOUTUBE) to ClipPlatform.YOUTUBE,
            ClipLink("https://www.youtube.com/shorts/abcdefghijk", ClipPlatform.YOUTUBE) to ClipPlatform.YOUTUBE,
            ClipLink("https://www.instagram.com/share/ExampleToken9", ClipPlatform.INSTAGRAM) to ClipPlatform.INSTAGRAM,
            ClipLink("https://instagram.com/reel/ExampleToken9/", ClipPlatform.INSTAGRAM) to ClipPlatform.INSTAGRAM,
            ClipLink("https://vt.tiktok.com/ExampleToken9/", ClipPlatform.TIKTOK) to ClipPlatform.TIKTOK,
            ClipLink("https://www.tiktok.com/@demo/video/123456789", ClipPlatform.TIKTOK) to ClipPlatform.TIKTOK,
            ClipLink("https://fb.watch/ExampleToken9/", ClipPlatform.FACEBOOK) to ClipPlatform.FACEBOOK,
            ClipLink("https://facebook.com/reel/123456789", ClipPlatform.FACEBOOK) to ClipPlatform.FACEBOOK,
            ClipLink("https://youtube.com.evil.example/watch?v=abcdefghijk", ClipPlatform.YOUTUBE) to null,
            ClipLink("https://youtu.be/abcdefghijk", ClipPlatform.INSTAGRAM) to null,
            ClipLink("https://example.com/instagram/reel/ExampleToken9", ClipPlatform.INSTAGRAM) to null,
            ClipLink("https://www.youtube.com@evil.example/watch?v=abcdefghijk", ClipPlatform.YOUTUBE) to null,
            ClipLink("http://www.youtube.com/watch?v=abcdefghijk", ClipPlatform.YOUTUBE) to null,
            ClipLink("https://www.youtube.com/playlist?list=abcdef", ClipPlatform.YOUTUBE) to null
        )
        fixtures.forEach { (link, expected) -> assertEquals(link.url, expected, sourcePlatformForBadge(link)) }
    }
}
