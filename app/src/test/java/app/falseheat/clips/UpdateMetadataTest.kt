package app.falseheat.clips

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateMetadataTest {
    private val cert = "a".repeat(64)
    private fun metadata() = JSONObject().put("versionCode", 2).put("versionName", "0.1.1")
        .put("url", "https://github.com/ivan-s-2001/klips/releases/download/v0.1.1/Klips-0.1.1.apk")
        .put("sha256", "b".repeat(64)).put("size", 100_000_000L)
        .put("certificateSha256", cert).put("packageName", "app.falseheat.clips").put("channel", "stable")

    @Test fun exactRepoSignatureAndVersionAreRequired() {
        assertEquals(2L, parseUpdate(metadata(), 1, cert)?.versionCode)
        assertNull(parseUpdate(metadata(), 2, cert))
        assertTrue(runCatching { parseUpdate(metadata().put("url", "https://example.com/Klips.apk"), 1, cert) }.isFailure)
        assertTrue(runCatching { parseUpdate(metadata().put("packageName", "another.app"), 1, cert) }.isFailure)
        assertTrue(runCatching { parseUpdate(metadata().put("certificateSha256", "c".repeat(64)), 1, cert) }.isFailure)
        assertTrue(runCatching { parseUpdate(metadata().put("sha256", "invalid"), 1, cert) }.isFailure)
        assertTrue(runCatching { parseUpdate(metadata().put("size", 999_999_999), 1, cert) }.isFailure)
    }
}
