package app.falseheat.clips

import java.net.URI
import java.util.Locale
import org.json.JSONObject

/** Original client of documented Cobalt API 11.7.1, not a bundled server:
 * https://github.com/imputnet/cobalt/blob/a636575b09de1fc55d9b8cd98cac88f5f2f16b42/docs/api.md
 * Use only an owner-operated or explicitly permitted instance.
 */
internal data class CobaltEndpoint private constructor(val uri:URI) {
    val value get()=uri.toASCIIString()
    companion object {
        fun parse(raw:String):CobaltEndpoint?=runCatching {
            val value=raw.trim().takeIf{it.length in 9..512}?:return null
            val u=URI(value)
            val host=u.host?.lowercase(Locale.ROOT)?.trimEnd('.')?:return null
            require(u.scheme.equals("https",true)&&u.userInfo==null&&u.rawQuery==null&&u.rawFragment==null)
            require(host.isNotBlank()&&host!="cobalt.tools"&&!host.endsWith(".cobalt.tools"))
            require(u.port==-1||u.port in 1..65535)
            require(u.rawPath.isNullOrEmpty()||u.rawPath=="/")
            CobaltEndpoint(URI("https",null,host,u.port,"/",null,null))
        }.getOrNull()
    }
    fun ownedTunnel(raw:String):URI?=runCatching{
        require(raw.length in 1..8192)
        val u=URI(raw)
        require(u.scheme.equals("https",true)&&u.host.equals(uri.host,true)&&(if(u.port<0)443 else u.port)==(if(uri.port<0)443 else uri.port))
        require(u.userInfo==null&&u.rawFragment==null&&u.rawPath=="/tunnel"&&!u.rawQuery.isNullOrBlank())
        u
    }.getOrNull()
}
internal sealed interface CobaltReply {
    data class Media(val tunnel:URI,val title:String?):CobaltReply
    data class Failure(val error:ClipError):CobaltReply
}
internal fun cobaltRequest(link:ClipLink,quality:Quality):JSONObject {
    require((parseSharedClip(link.url) as? LinkResult.Accepted)?.link==link)
    // Only an authorized video retaining its accessible source sound; no
    // audio-only, separate original sound, cookies or protection overrides.
    return JSONObject().put("url",link.url).put("downloadMode","auto")
        .put("videoQuality",quality.resolution?.toString()?:"1080")
        .put("filenameStyle","basic").put("alwaysProxy",true).put("localProcessing","disabled")
        .put("youtubeVideoCodec","h264").put("youtubeVideoContainer","mp4")
        .put("allowH265",false).put("tiktokFullAudio",false).put("youtubeBetterAudio",false).put("youtubeHLS",false)
}
internal fun cobaltResponse(endpoint:CobaltEndpoint,body:JSONObject):CobaltReply=when(body.optString("status")){
    "tunnel" -> {
        val target=endpoint.ownedTunnel(body.optString("url"))
        if(target==null)CobaltReply.Failure(ClipError.COBALT_RESPONSE)
        else CobaltReply.Media(target,body.optString("filename").filter{!it.isISOControl()}.take(180)
            .substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').trim().takeIf{it.isNotBlank()})
    }
    "redirect","local-processing"->CobaltReply.Failure(ClipError.COBALT_RESPONSE)
    "picker"->CobaltReply.Failure(ClipError.COBALT_MULTIPLE)
    "error"->{
        val code=body.optJSONObject("error")?.optString("code","").orEmpty().lowercase(Locale.ROOT)
        CobaltReply.Failure(when{
            "auth" in code||"login" in code||"private" in code->ClipError.AUTH_REQUIRED
            "blocked" in code||"forbidden" in code||"protected" in code||"copyright" in code||"drm" in code->ClipError.BLOCKED
            "rate" in code||"timeout" in code||"connection" in code->ClipError.NETWORK
            "unsupported" in code||"format" in code||"no_video" in code->ClipError.UNSUPPORTED
            else->ClipError.UNAVAILABLE
        })
    }
    else->CobaltReply.Failure(ClipError.COBALT_RESPONSE)
}
