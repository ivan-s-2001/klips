package app.falseheat.clips
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class CobaltProtocolTest{
    @Test fun endpointsAreExplicitHttpsRootAndNeverOfficialPublicService(){
        assertEquals("https://my-server.example.test/",CobaltEndpoint.parse("https://My-Server.example.test")?.value)
        listOf("http://192.168.1.2:9000/","https://api.cobalt.tools/","https://API.COBALT.TOOLS./","https://x.cobalt.tools/",
            "https://u:p@owner.test/","https://owner.test/path","https://owner.test/?key=x","https://owner.test/#x","file:///tmp/x").forEach{assertNull(it,CobaltEndpoint.parse(it))}
    }
    @Test fun requestIsSingleVideoAndNormalSourceSound(){
        val link=(parseSharedClip("https://youtu.be/abcdefghijk") as LinkResult.Accepted).link
        val b=cobaltRequest(link,Quality.HD)
        assertEquals(link.url,b.getString("url"));assertEquals("auto",b.getString("downloadMode"));assertEquals("720",b.getString("videoQuality"))
        assertEquals("disabled",b.getString("localProcessing"));assertTrue(b.getBoolean("alwaysProxy"))
        assertFalse(b.getBoolean("tiktokFullAudio"));assertFalse(b.has("audioFormat"));assertFalse(b.has("cookies"));assertFalse(b.has("watermark"))
    }
    @Test fun sameOriginTunnelOnlyAndNoUnrequestedPickerOrAudio(){
        val e=requireNotNull(CobaltEndpoint.parse("https://owner.test:8443/"))
        fun r(s:String,u:String)=JSONObject().put("status",s).put("url",u).put("filename","fixture.mp4")
        assertTrue(cobaltResponse(e,r("tunnel","https://owner.test:8443/tunnel?id=local")) is CobaltReply.Media)
        listOf("https://evil.test/tunnel?id=x","https://owner.test/tunnel?id=x","http://owner.test:8443/tunnel?id=x",
            "https://owner.test:8443/other?id=x","https://owner.test:8443/tunnel").forEach{assertEquals(CobaltReply.Failure(ClipError.COBALT_RESPONSE),cobaltResponse(e,r("tunnel",it)))}
        assertEquals(CobaltReply.Failure(ClipError.COBALT_RESPONSE),cobaltResponse(e,r("redirect","https://x.test/video.mp4")))
        assertEquals(CobaltReply.Failure(ClipError.COBALT_MULTIPLE),cobaltResponse(e,JSONObject().put("status","picker")))
        for((code,error) in listOf("error.api.auth.required" to ClipError.AUTH_REQUIRED,"error.api.content.blocked" to ClipError.BLOCKED,
            "error.api.rate-limit.exceeded" to ClipError.NETWORK))
            assertEquals(CobaltReply.Failure(error),cobaltResponse(e,JSONObject().put("status","error").put("error",JSONObject().put("code",code))))
    }
}
class WelcomePolicyTest{
    @Test fun cleanInstallationShowsOnlyOnceAndUpgradeNeverForcesWelcome(){
        assertTrue(shouldShowWelcome(0,false,false));assertFalse(shouldShowWelcome(WELCOME_VERSION,false,false))
        assertFalse(shouldShowWelcome(0,true,false));assertFalse(shouldShowWelcome(0,false,true))
    }
}
