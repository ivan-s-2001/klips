package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class PublicShareTest {
    private fun accepted(url: String): ClipLink = (parseSharedClip(url) as LinkResult.Accepted).link

    @Test fun canonicalizesSupportedSingleVideoShares() {
        val cases = listOf(
            "https://www.instagram.com/share/Example_9A" to "https://www.instagram.com/share/Example_9A",
            "https://instagram.com/share/Example_9A/?igsh=x" to "https://www.instagram.com/share/Example_9A",
            "https://instagram.com/share/reel/Example_9A?igsh=track" to "https://www.instagram.com/share/reel/Example_9A/",
            "https://instagram.com/share/p/Example_9A" to "https://www.instagram.com/share/p/Example_9A/",
            "https://instagram.com/account/reels/ExampleReel1/" to "https://www.instagram.com/reel/ExampleReel1/",
            "https://youtube.com/live/abcdefghijk?si=x" to "https://www.youtube.com/watch?v=abcdefghijk",
            "https://youtube.com/embed/abcdefghijk?start=4" to "https://www.youtube.com/watch?v=abcdefghijk",
            "https://youtu.be/abcdefghijk?si=x" to "https://www.youtube.com/watch?v=abcdefghijk",
            "https://m.youtube.com/watch?v=abcdefghijk&list=PLabc" to "https://www.youtube.com/watch?v=abcdefghijk",
            "https://www.tiktok.com/t/ExampleToken/" to "https://www.tiktok.com/t/ExampleToken/",
            "https://vm.tiktok.com/ExampleToken?track=x" to "https://vm.tiktok.com/ExampleToken/",
            "https://vt.tiktok.com/ExampleToken/" to "https://vt.tiktok.com/ExampleToken/",
            "https://m.tiktok.com/share/video/1234567890123456789/?track=x" to "https://www.tiktok.com/share/video/1234567890123456789",
            "https://www.tiktok.com/@example/video/1234567890123456789" to "https://www.tiktok.com/@example/video/1234567890123456789",
            "https://www.facebook.com/share/r/ExampleToken/" to "https://www.facebook.com/share/r/ExampleToken/",
            "https://www.facebook.com/share/v/ExampleToken/" to "https://www.facebook.com/share/v/ExampleToken/",
            "https://fb.watch/ExampleToken?track=x" to "https://fb.watch/ExampleToken/",
            "https://m.facebook.com/watch/?v=1234567890&track=x" to "https://www.facebook.com/watch/?v=1234567890",
            "https://www.facebook.com/video.php?v=1234567890" to "https://www.facebook.com/watch/?v=1234567890",
            "https://www.facebook.com/example/videos/1234567890/" to "https://www.facebook.com/watch/?v=1234567890",
            "https://www.facebook.com/reel/1234567890?track=x" to "https://www.facebook.com/reel/1234567890"
        )
        cases.forEach { (input, expected) ->
            assertEquals(input, expected, accepted(input).url)
            assertEquals(input, accepted(input), accepted(expected))
        }
    }

    @Test fun rejectsUnsupportedCollectionsSpoofsAndMalformedShares() {
        listOf(
            "https://instagram.com/share/", "https://instagram.com/share/a/b/c", "https://instagram.com/share/%61bc",
            "https://instagram.com/share/Example_9A/another", "https://instagram.com.evil.example/share/Example_9A",
            "https://instagram.com/reels/audio/1234567890/", "https://instagram.com/stories/example/123456", "https://instagram.com/example/",
            "https://youtube.com/playlist?list=PLexample", "https://youtube.com/@example", "https://youtube.com/clip/UgkxExample", "https://music.youtube.com/watch?v=abcdefghijk",
            "https://tiktok.com/@example/live", "https://tiktok.com/@example", "https://tiktok.com/music/Example-1234567", "https://tiktok.com/tag/example",
            "https://vm.tiktok.com.evil.example/ExampleToken", "https://facebook.com/example", "https://facebook.com/watch/?v=1234567890&v=1234567891",
            "https://facebook.com/share/p/ExampleToken", "https://facebook.com/flx/warn?u=https://example.com", "https://fb.watch/ExampleToken/another"
        ).forEach { assertTrue(it, parseSharedClip(it) is LinkResult.Rejected) }
    }

    @Test fun followsBoundedSamePlatformRedirectsWithoutFetchingCanonicalContent() {
        var requests = 0
        val result = resolvePublicShare(accepted("https://www.instagram.com/share/Example_9A")) { uri ->
            requests++
            when (uri.path) {
                "/share/Example_9A" -> RedirectHeaders(302, "/share/reel/NextToken1/?igsh=a")
                "/share/reel/NextToken1/" -> RedirectHeaders(302, "https://www.instagram.com/reel/ExampleReel1/?gwpx=x%3D%3D")
                else -> error("Unexpected network request")
            }
        }
        assertEquals("https://www.instagram.com/reel/ExampleReel1/", result)
        assertEquals(2, requests)
        val pairs = listOf(
            Triple("https://instagram.com/share/ExampleToken", "/p/ExamplePost1/?track=x", "https://www.instagram.com/p/ExamplePost1/"),
            Triple("https://vm.tiktok.com/ExampleToken/", "https://www.tiktok.com/@example/video/1234567890123456789?track=x", "https://www.tiktok.com/@example/video/1234567890123456789"),
            Triple("https://tiktok.com/t/ExampleToken", "https://m.tiktok.com/share/video/1234567890123456789", "https://www.tiktok.com/share/video/1234567890123456789"),
            Triple("https://fb.watch/ExampleToken/", "https://m.facebook.com/watch/?v=1234567890&tracking=x", "https://www.facebook.com/watch/?v=1234567890"),
            Triple("https://facebook.com/share/r/ExampleToken", "https://facebook.com/reel/1234567890?track=x", "https://www.facebook.com/reel/1234567890")
        )
        pairs.forEach { (source, location, expected) ->
            var calls = 0
            assertEquals(expected, resolvePublicShare(accepted(source)) { calls++; RedirectHeaders(307, location) })
            assertEquals(1, calls)
        }
    }

    @Test fun canonicalVideosNeedNoShortLinkRequest() {
        listOf("https://www.instagram.com/reel/ExampleReel1/", "https://youtu.be/abcdefghijk", "https://www.tiktok.com/@example/video/1234567890",
            "https://facebook.com/watch/?v=1234567890").forEach { source ->
            val link = accepted(source)
            assertEquals(link.url, resolvePublicShare(link) { error("Unexpected network request") })
        }
    }

    @Test fun rejectsAuthCrossHostMalformedAndUnavailableRedirects() {
        val source = accepted("https://www.instagram.com/share/Example_9A")
        val cases = listOf(
            RedirectHeaders(302, "/accounts/login/?next=/reel/ExampleReel1/") to ClipError.AUTH_REQUIRED,
            RedirectHeaders(401, null) to ClipError.AUTH_REQUIRED,
            RedirectHeaders(403, null) to ClipError.BLOCKED,
            RedirectHeaders(302, "https://evil.example/reel/ExampleReel1") to ClipError.BLOCKED,
            RedirectHeaders(302, "http://www.instagram.com/reel/ExampleReel1") to ClipError.BLOCKED,
            RedirectHeaders(302, "https://evil.example@www.instagram.com/reel/ExampleReel1") to ClipError.BLOCKED,
            RedirectHeaders(302, "https://www.instagram.com:8888/reel/ExampleReel1") to ClipError.BLOCKED,
            RedirectHeaders(302, "/bad location") to ClipError.SHARE_LINK,
            RedirectHeaders(302, "/accounts/unknown") to ClipError.SHARE_LINK,
            RedirectHeaders(200, null) to ClipError.SHARE_LINK,
            RedirectHeaders(429, null) to ClipError.NETWORK,
            RedirectHeaders(302, "/share/Example_9A/") to ClipError.SHARE_LINK
        )
        cases.forEach { (headers, expected) ->
            var calls = 0
            try {
                resolvePublicShare(source) { calls++; headers }
                fail("Should fail closed")
            } catch (failure: PublicAccessFailure) {
                assertEquals(expected, failure.reason)
                assertEquals(1, calls)
            }
        }
        listOf("https://vm.tiktok.com/ExampleToken/", "https://fb.watch/ExampleToken/").forEach { url ->
            try {
                resolvePublicShare(accepted(url)) { RedirectHeaders(302, "https://www.instagram.com/reel/ExampleReel1/") }
                fail("Cross-platform redirect must not be followed")
            } catch (failure: PublicAccessFailure) {
                assertEquals(ClipError.BLOCKED, failure.reason)
            }
        }
    }

    @Test fun neverFollowsUnboundedRedirectChains() {
        var calls = 0
        try {
            resolvePublicShare(accepted("https://instagram.com/share/ExampleToken1")) {
                calls++
                RedirectHeaders(302, "/share/ExampleToken${calls + 1}")
            }
            fail("Should stop after four requests")
        } catch (failure: PublicAccessFailure) {
            assertEquals(ClipError.SHARE_LINK, failure.reason)
            assertEquals(4, calls)
        }
    }
}
