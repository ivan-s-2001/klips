package app.falseheat.clips

import org.json.JSONObject
import java.net.URI
import java.util.Locale

/** Original, local media-plan abstraction inspired by the separation of
 * selection/remux/merge in Cobalt. It is not a service, endpoint, or bypass.
 * Direct addresses exist in memory only and are never logged or stored. */
internal class LocalMediaFormat(
    val id:String,val address:URI,val container:String,val videoCodec:String,val audioCodec:String,
    val height:Int,val fps:Double,val bitrate:Double,val size:Long?
) {
    val video get()=videoCodec.isNotBlank()&&videoCodec!="none"
    val audio get()=audioCodec.isNotBlank()&&audioCodec!="none"
    override fun toString()="LocalMediaFormat(id=$id,container=$container,height=$height)"
}

internal sealed interface LocalMediaPlan {
    data class Progressive(val format:LocalMediaFormat):LocalMediaPlan
    data class Separate(val video:LocalMediaFormat,val audio:LocalMediaFormat):LocalMediaPlan
    data class Delegate(val reason:Reason):LocalMediaPlan
    data class Unavailable(val reason:ClipError):LocalMediaPlan
    enum class Reason { NO_DIRECT_COMPATIBLE, STREAM_MANIFEST, EXPLICIT_SILENCE }
}

internal const val LOCAL_MEDIA_LIMIT=500L*1024*1024

/** Allow only known media CDN namespaces of the selected platform. No private
 * network destinations, userinfo, arbitrary URLs or HTTP downgrade. A new
 * hostname needs a reviewed allowlist addition, not a bypass fallback. */
internal fun directMediaAddress(platform:ClipPlatform,raw:String):URI? {
    if(raw.length !in 1..8192 || raw.any{it.isISOControl()})return null
    val uri=runCatching{URI(raw)}.getOrNull()?:return null
    val host=uri.host?.lowercase(Locale.ROOT)?:return null
    if(!uri.scheme.equals("https",true)||uri.rawUserInfo!=null||uri.port !in setOf(-1,443)||uri.rawFragment!=null)return null
    val suffixes=when(platform){
        ClipPlatform.YOUTUBE->setOf("googlevideo.com")
        ClipPlatform.INSTAGRAM->setOf("cdninstagram.com","fbcdn.net")
        ClipPlatform.FACEBOOK->setOf("fbcdn.net")
        ClipPlatform.TIKTOK->setOf("tiktokcdn.com","tiktokcdn-us.com","tiktokcdn-eu.com")
    }
    if(suffixes.none{host==it||host.endsWith(".$it")})return null
    if(uri.rawPath.isNullOrBlank()||uri.rawPath.contains('\\'))return null
    return uri
}

private fun JSONObject.stringOrEmpty(key:String)=optString(key,"").takeUnless{it=="null"}.orEmpty()
private fun JSONObject.positiveLong(key:String)=optLong(key,-1L).takeIf{it>0}
private fun JSONObject.safeDouble(key:String)=optDouble(key,0.0).takeIf{it.isFinite()&&it>=0}?:0.0
private fun compatibleVideo(codec:String)=codec.startsWith("avc1")||codec.startsWith("h264")
private fun compatibleAudio(codec:String)=codec.startsWith("mp4a")||codec.startsWith("aac")

/** Plan only from explicitly accessible extractor metadata. Unknown or
 * incompatible formats fall back to the existing permitted local engine,
 * never to a public proxy or a protection/authentication workaround. */
internal fun localMediaPlan(platform:ClipPlatform,quality:Quality,info:JSONObject):LocalMediaPlan {
    if(info.has("has_drm")&&!info.isNull("has_drm")&&info.opt("has_drm")!=false)return LocalMediaPlan.Unavailable(ClipError.BLOCKED)
    val availability=info.stringOrEmpty("availability")
    if(availability in setOf("private","needs_auth","premium_only","subscriber_only"))
        return LocalMediaPlan.Unavailable(ClipError.AUTH_REQUIRED)
    if(info.optBoolean("is_live",false)||info.stringOrEmpty("live_status") in setOf("is_live","is_upcoming")||
        info.safeDouble("duration")>600.0)return LocalMediaPlan.Unavailable(ClipError.UNSUPPORTED)
    if(info.stringOrEmpty("_type") in setOf("playlist","multi_video"))return LocalMediaPlan.Unavailable(ClipError.UNSUPPORTED)
    val formats=info.optJSONArray("formats")?:return LocalMediaPlan.Delegate(LocalMediaPlan.Reason.NO_DIRECT_COMPATIBLE)
    var manifest=false
    val usable=buildList {
        for(i in 0 until formats.length().coerceAtMost(2000)){
            val f=formats.optJSONObject(i)?:continue
            if(f.has("has_drm")&&!f.isNull("has_drm")&&f.opt("has_drm")!=false)continue
            val protocol=f.stringOrEmpty("protocol")
            if(protocol.contains("m3u8")||protocol.contains("dash")){manifest=true;continue}
            if(protocol !in setOf("https","http"))continue
            // Do not copy upstream headers containing credentials, cookies,
            // spoofed clients or arbitrary private request context.
            val headers=f.optJSONObject("http_headers")
            if(headers!=null&&headers.keys().asSequence().any{key->
                key.equals("authorization",true)||key.equals("cookie",true)||key.equals("proxy-authorization",true)
            })continue
            val url=directMediaAddress(platform,f.stringOrEmpty("url"))?:continue
            val size=f.positiveLong("filesize")?:f.positiveLong("filesize_approx")
            if(size!=null&&size>LOCAL_MEDIA_LIMIT)continue
            val id=f.stringOrEmpty("format_id").take(100)
            val ext=f.stringOrEmpty("ext").lowercase(Locale.ROOT)
            val vc=f.stringOrEmpty("vcodec").lowercase(Locale.ROOT)
            val ac=f.stringOrEmpty("acodec").lowercase(Locale.ROOT)
            val height=f.optInt("height",0).coerceIn(0,10000)
            add(LocalMediaFormat(id,url,ext,vc,ac,height,f.safeDouble("fps"),f.safeDouble("tbr"),size))
        }
    }
    fun validHeight(f:LocalMediaFormat)=quality.resolution?.let{f.height==0||f.height<=it}?:true
    val videoOrder=compareBy<LocalMediaFormat>{it.height}.thenBy{it.fps}.thenBy{it.bitrate}
    val progressive=usable.filter{it.container=="mp4"&&it.video&&it.audio&&validHeight(it)&&compatibleVideo(it.videoCodec)&&compatibleAudio(it.audioCodec)}.maxWithOrNull(videoOrder)
    val audio=usable.filter{it.container in setOf("m4a","mp4","aac")&&!it.video&&it.audio&&compatibleAudio(it.audioCodec)}.sortedByDescending{it.bitrate}
    val separate=usable.filter{it.container=="mp4"&&it.video&&!it.audio&&validHeight(it)&&compatibleVideo(it.videoCodec)}
        .sortedWith(videoOrder.reversed()).firstNotNullOfOrNull{v->
            audio.firstOrNull{a->(v.size?:0)+(a.size?:0)<=LOCAL_MEDIA_LIMIT}?.let{a->LocalMediaPlan.Separate(v,a)}
        }
    if(progressive!=null&&(separate==null||videoOrder.compare(progressive,separate.video)>=0))return LocalMediaPlan.Progressive(progressive)
    if(separate!=null)return separate
    if(sourceExplicitlySilent(info))return LocalMediaPlan.Delegate(LocalMediaPlan.Reason.EXPLICIT_SILENCE)
    return LocalMediaPlan.Delegate(if(manifest)LocalMediaPlan.Reason.STREAM_MANIFEST else LocalMediaPlan.Reason.NO_DIRECT_COMPATIBLE)
}
