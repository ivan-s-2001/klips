package app.falseheat.clips

import java.net.URI
import java.util.Locale

enum class ClipPlatform(val label: String) {
    YOUTUBE("YouTube"), INSTAGRAM("Instagram"), TIKTOK("TikTok"), FACEBOOK("Facebook")
}

data class ClipLink(val url: String, val platform: ClipPlatform)

enum class LinkFailure { EMPTY, MULTIPLE, INVALID, UNSUPPORTED }

sealed interface LinkResult {
    data class Accepted(val link: ClipLink) : LinkResult
    data class Rejected(val reason: LinkFailure) : LinkResult
}

private val httpLink = Regex("""https?://[^\s<>\u0000-\u001F]+""", RegexOption.IGNORE_CASE)
private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
private val instagramId = Regex("[A-Za-z0-9_-]{5,64}")
private val token = Regex("[A-Za-z0-9_-]{3,100}")
private val tiktokUser = Regex("@[A-Za-z0-9._]{1,64}")
private val digits = Regex("[0-9]{5,40}")

/** Only explicit public single-video links. Remove tracking/playlist parameters and reject
 * credentials, arbitrary schemes/hosts, channel pages, playlists and userinfo spoofing. */
fun parseSharedClip(text: String?): LinkResult {
    if (text.isNullOrBlank()) return LinkResult.Rejected(LinkFailure.EMPTY)
    if (text.length > 12000) return LinkResult.Rejected(LinkFailure.INVALID)
    val links = httpLink.findAll(text).map { it.value.trimEnd('.', ',', ';', '!', ')', ']', '}', '"', '\'') }.distinct().toList()
    if (links.isEmpty()) return LinkResult.Rejected(LinkFailure.INVALID)
    if (links.size != 1) return LinkResult.Rejected(LinkFailure.MULTIPLE)
    val raw = links.single()
    if (raw.length > 2048) return LinkResult.Rejected(LinkFailure.INVALID)
    val uri = runCatching { URI(raw) }.getOrNull() ?: return LinkResult.Rejected(LinkFailure.INVALID)
    val host = uri.host?.lowercase(Locale.ROOT) ?: return LinkResult.Rejected(LinkFailure.INVALID)
    if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null || uri.port !in listOf(-1, 443) ||
        uri.rawPath.orEmpty().contains('%') || uri.rawPath.orEmpty().contains('\\'))
        return LinkResult.Rejected(LinkFailure.INVALID)
    val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
    val canonical: ClipLink? = when (host) {
        "youtu.be" -> parts.singleOrNull()?.takeIf(youtubeId::matches)
            ?.let { ClipLink("https://www.youtube.com/watch?v=$it", ClipPlatform.YOUTUBE) }
        "youtube.com", "www.youtube.com", "m.youtube.com" -> {
            val id = when {
                parts.size == 2 && parts[0] in setOf("shorts", "live", "embed", "v") -> parts[1]
                parts == listOf("watch") -> uri.rawQuery.orEmpty().split('&').filter { it.startsWith("v=") }
                    .singleOrNull()?.substringAfter('=')
                else -> null
            }
            id?.takeIf(youtubeId::matches)?.let { ClipLink("https://www.youtube.com/watch?v=$it", ClipPlatform.YOUTUBE) }
        }
        "instagram.com", "www.instagram.com" -> when {
            parts.size == 2 && parts[0] in setOf("reel", "reels", "p") && instagramId.matches(parts[1]) ->
                ClipLink("https://www.instagram.com/${if (parts[0] == "reels") "reel" else parts[0]}/${parts[1]}/", ClipPlatform.INSTAGRAM)
            parts.size == 3 && parts[0].matches(Regex("[A-Za-z0-9._]{1,30}")) && parts[0] != "share" && parts[1] in setOf("p", "reel", "reels") && instagramId.matches(parts[2]) ->
                ClipLink("https://www.instagram.com/${if (parts[1] == "reels") "reel" else parts[1]}/${parts[2]}/", ClipPlatform.INSTAGRAM)
            parts.size == 2 && parts[0] == "share" && token.matches(parts[1]) ->
                ClipLink("https://www.instagram.com/share/${parts[1]}", ClipPlatform.INSTAGRAM)
            parts.size == 3 && parts[0] == "share" && parts[1] in setOf("reel", "p") && token.matches(parts[2]) ->
                ClipLink("https://www.instagram.com/share/${parts[1]}/${parts[2]}/", ClipPlatform.INSTAGRAM)
            else -> null
        }
        "tiktok.com", "www.tiktok.com", "m.tiktok.com" -> when {
            parts.size == 3 && tiktokUser.matches(parts[0]) && parts[1] == "video" && digits.matches(parts[2]) ->
                ClipLink("https://www.tiktok.com/${parts[0]}/video/${parts[2]}", ClipPlatform.TIKTOK)
            parts.size == 2 && parts[0] == "t" && token.matches(parts[1]) ->
                ClipLink("https://www.tiktok.com/t/${parts[1]}/", ClipPlatform.TIKTOK)
            parts.size == 3 && parts[0] == "share" && parts[1] == "video" && digits.matches(parts[2]) ->
                ClipLink("https://www.tiktok.com/share/video/${parts[2]}", ClipPlatform.TIKTOK)
            parts.size == 2 && parts[0] == "embed" && digits.matches(parts[1]) ->
                ClipLink("https://www.tiktok.com/embed/${parts[1]}", ClipPlatform.TIKTOK)
            else -> null
        }
        "vm.tiktok.com", "vt.tiktok.com" -> parts.singleOrNull()?.takeIf(token::matches)
            ?.let { ClipLink("https://$host/$it/", ClipPlatform.TIKTOK) }
        "facebook.com", "www.facebook.com", "m.facebook.com", "web.facebook.com" -> when {
            parts.size == 2 && parts[0] == "reel" && digits.matches(parts[1]) ->
                ClipLink("https://www.facebook.com/reel/${parts[1]}", ClipPlatform.FACEBOOK)
            parts.size == 3 && parts[0] == "share" && parts[1] in setOf("r", "v") && token.matches(parts[2]) ->
                ClipLink("https://www.facebook.com/share/${parts[1]}/${parts[2]}/", ClipPlatform.FACEBOOK)
            parts.size == 2 && parts[0] == "share" && token.matches(parts[1]) ->
                ClipLink("https://www.facebook.com/share/${parts[1]}/", ClipPlatform.FACEBOOK)
            parts in listOf(listOf("watch"), listOf("video.php")) ->
                uri.rawQuery.orEmpty().split('&').filter { it.startsWith("v=") }.singleOrNull()
                    ?.substringAfter('=')?.takeIf(digits::matches)?.let { ClipLink("https://www.facebook.com/watch/?v=$it", ClipPlatform.FACEBOOK) }
            parts.size == 2 && parts[0] == "videos" && digits.matches(parts[1]) ->
                ClipLink("https://www.facebook.com/watch/?v=${parts[1]}", ClipPlatform.FACEBOOK)
            parts.size == 3 && parts[0].matches(Regex("[A-Za-z0-9._-]{1,100}")) && parts[1] == "videos" && digits.matches(parts[2]) ->
                ClipLink("https://www.facebook.com/watch/?v=${parts[2]}", ClipPlatform.FACEBOOK)
            else -> null
        }
        "fb.watch" -> parts.singleOrNull()?.takeIf(token::matches)?.let { ClipLink("https://fb.watch/$it/", ClipPlatform.FACEBOOK) }
        else -> null
    }
    return canonical?.let { LinkResult.Accepted(it) } ?: LinkResult.Rejected(LinkFailure.UNSUPPORTED)
}
