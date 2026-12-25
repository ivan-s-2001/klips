package app.falseheat.clips
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LocalMediaPlanTest {
    private fun format(id:String,height:Int,video:String,audio:String,ext:String="mp4",size:Long=10_000):JSONObject =
        JSONObject().put("format_id",id).put("height",height).put("vcodec",video).put("acodec",audio)
            .put("ext",ext).put("protocol","https").put("url","https://fixture.googlevideo.com/video/$id").put("filesize",size)
    private fun info(vararg values:JSONObject)=JSONObject().put("duration",2).put("availability","public").put("formats",JSONArray(values.toList()))
    @Test fun choosesExistingProgressiveAtEqualQualityAndSeparateAtHigherRequestedQuality(){
        val low=format("low",720,"avc1.4d","mp4a.40")
        val high=format("high",1080,"avc1.4d","none")
        val audio=format("audio",0,"none","mp4a.40","m4a")
        val normal=localMediaPlan(ClipPlatform.YOUTUBE,Quality.HD,info(low,high,audio)) as LocalMediaPlan.Progressive
        assertEquals("low",normal.format.id)
        val full=localMediaPlan(ClipPlatform.YOUTUBE,Quality.FHD,info(low,high,audio)) as LocalMediaPlan.Separate
        assertEquals("high",full.video.id);assertEquals("audio",full.audio.id)
    }
    @Test fun rejectedCredentialsDrmSizeAndHostCannotBecomeDirectPlan(){
        val forbidden=format("cookie",1080,"avc1.4d","mp4a.40").put("http_headers",JSONObject().put("Cookie","fixture"))
        val large=format("large",1080,"avc1.4d","mp4a.40",size=LOCAL_MEDIA_LIMIT+1)
        val drm=format("drm",1080,"avc1.4d","mp4a.40").put("has_drm",true)
        val bad=format("host",1080,"avc1.4d","mp4a.40").put("url","https://googlevideo.com.evil.example/video")
        assertTrue(localMediaPlan(ClipPlatform.YOUTUBE,Quality.AUTO,info(forbidden,large,drm,bad)) is LocalMediaPlan.Delegate)
        assertEquals(LocalMediaPlan.Unavailable(ClipError.BLOCKED),localMediaPlan(ClipPlatform.YOUTUBE,Quality.AUTO,info(drm).put("has_drm",true)))
        assertEquals(LocalMediaPlan.Unavailable(ClipError.AUTH_REQUIRED),localMediaPlan(ClipPlatform.YOUTUBE,Quality.AUTO,info(bad).put("availability","private")))
        val secure="https://video.cdninstagram.com/a?token=fixture"
        assertNotNull(directMediaAddress(ClipPlatform.INSTAGRAM,secure))
        assertNull(directMediaAddress(ClipPlatform.INSTAGRAM,secure.replace("https:","http:")))
        assertNull(directMediaAddress(ClipPlatform.YOUTUBE,secure))
        assertNull(directMediaAddress(ClipPlatform.YOUTUBE,"https://user@fixture.googlevideo.com/path"))
        assertNull(directMediaAddress(ClipPlatform.YOUTUBE,"https://127.0.0.1/video"))
    }
    @Test fun hlsAndExplicitSilentNeverBecomePretendAudioVideo(){
        val hls=format("hls",720,"avc1","mp4a").put("protocol","m3u8_native")
        val silent=format("silent",720,"avc1","none")
        assertEquals(LocalMediaPlan.Delegate(LocalMediaPlan.Reason.STREAM_MANIFEST),localMediaPlan(ClipPlatform.YOUTUBE,Quality.HD,info(hls)))
        assertEquals(LocalMediaPlan.Delegate(LocalMediaPlan.Reason.EXPLICIT_SILENCE),localMediaPlan(ClipPlatform.YOUTUBE,Quality.HD,info(silent)))
    }
}
