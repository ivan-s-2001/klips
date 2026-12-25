package app.falseheat.clips

import java.net.URI

/** Stable source media identity only when the canonical parser actually
 * exposes the provider's media ID. Unresolved short-link tokens are not
 * guessed to be media IDs; only identical canonical short links coalesce.
 */
internal fun mediaIdentity(link:ClipLink):String? {
    val normalized=(parseSharedClip(link.url) as? LinkResult.Accepted)?.link?.takeIf{it.platform==link.platform}?:return null
    val uri=URI(normalized.url);val p=uri.path.orEmpty().split('/').filter{it.isNotBlank()}
    fun query(key:String)=uri.rawQuery.orEmpty().split('&').singleOrNull{it.startsWith("$key=")}?.substringAfter('=')
    val stableId=when(normalized.platform){
        ClipPlatform.YOUTUBE->query("v")
        ClipPlatform.INSTAGRAM->p.getOrNull(1)?.takeIf{p.size==2&&p.first() in setOf("p","reel")}
        ClipPlatform.TIKTOK->when{
            p.size==3&&p[1]=="video"->p[2]
            p.size==2&&p[0]=="embed"->p[1]
            else->null
        }
        ClipPlatform.FACEBOOK->when{
            p.size==2&&p[0]=="reel"->p[1]
            p==listOf("watch")->query("v")
            else->null
        }
    }
    return if(stableId!=null)"media:${normalized.platform.name}:$stableId"
        else "url:${normalized.platform.name}:${normalized.url}"
}
