package app.falseheat.clips

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

internal data class RedirectHeaders(val status: Int, val location: String?)
internal class PublicAccessFailure(val reason: ClipError) : Exception()

private val platformHosts = mapOf(
    ClipPlatform.INSTAGRAM to setOf("www.instagram.com", "instagram.com"),
    ClipPlatform.TIKTOK to setOf("www.tiktok.com", "tiktok.com", "m.tiktok.com", "vm.tiktok.com", "vt.tiktok.com"),
    ClipPlatform.FACEBOOK to setOf("www.facebook.com", "facebook.com", "m.facebook.com", "web.facebook.com", "fb.watch"),
    ClipPlatform.YOUTUBE to setOf("www.youtube.com", "youtube.com", "m.youtube.com", "youtu.be")
)

private fun publicPlatformUri(uri: URI, platform: ClipPlatform): Boolean =
    uri.scheme.equals("https", true) &&
        uri.host?.lowercase(Locale.ROOT) in platformHosts.getValue(platform) &&
        uri.rawUserInfo == null && uri.port in setOf(-1, 443) &&
        !uri.rawPath.orEmpty().contains('%') && !uri.rawPath.orEmpty().contains('\\')

private fun isShort(link: ClipLink): Boolean {
    val uri = URI(link.url)
    return when (link.platform) {
        ClipPlatform.INSTAGRAM -> uri.path.startsWith("/share/")
        ClipPlatform.TIKTOK -> uri.host in setOf("vm.tiktok.com", "vt.tiktok.com") || uri.path.startsWith("/t/")
        ClipPlatform.FACEBOOK -> uri.host == "fb.watch" || uri.path.startsWith("/share/")
        ClipPlatform.YOUTUBE -> false // youtu.be is converted directly by parseSharedClip
    }
}

private fun loginPath(uri: URI): Boolean {
    val parts = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
    return parts.firstOrNull() in setOf("login", "login.php", "checkpoint", "consent", "challenge") ||
        parts.take(2) == listOf("accounts", "login")
}

private fun fetchHeaders(uri: URI, method: String): RedirectHeaders {
    val connection = uri.toURL().openConnection() as HttpURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.requestMethod = method
        connection.connectTimeout = 12_000
        connection.readTimeout = 15_000
        // Headers only: never request canonical video/CDN here, read no body,
        // and attach no authorization, tokens, cookies or access workarounds.
        RedirectHeaders(connection.responseCode, connection.getHeaderField("Location"))
    } catch (e: IOException) {
        throw PublicAccessFailure(ClipError.NETWORK)
    } finally {
        connection.disconnect()
    }
}

/** Resolve only public first-party supported short-link redirects.
 * A canonical post/reel is returned without requesting it. */
internal fun resolvePublicShare(
    link: ClipLink,
    requestHeaders: (URI) -> RedirectHeaders = { uri ->
        fetchHeaders(uri, "HEAD").let { if (it.status in setOf(405, 501)) fetchHeaders(uri, "GET") else it }
    }
): String {
    if (!isShort(link)) return link.url
    var uri = URI(link.url)
    val visited = mutableSetOf<URI>()
    repeat(4) {
        if (!publicPlatformUri(uri, link.platform)) throw PublicAccessFailure(ClipError.BLOCKED)
        if (!visited.add(uri)) throw PublicAccessFailure(ClipError.SHARE_LINK)
        val (status, location) = requestHeaders(uri)
        when (status) {
            401 -> throw PublicAccessFailure(ClipError.AUTH_REQUIRED)
            403, 451 -> throw PublicAccessFailure(ClipError.BLOCKED)
            429, 500, 502, 503, 504 -> throw PublicAccessFailure(ClipError.NETWORK)
        }
        if (status !in setOf(301, 302, 303, 307, 308) || location.isNullOrBlank() || location.length > 2048)
            throw PublicAccessFailure(ClipError.SHARE_LINK)
        val next = runCatching { uri.resolve(URI(location)) }.getOrNull()
            ?: throw PublicAccessFailure(ClipError.SHARE_LINK)
        if (!publicPlatformUri(next, link.platform)) throw PublicAccessFailure(ClipError.BLOCKED)
        if (loginPath(next)) throw PublicAccessFailure(ClipError.AUTH_REQUIRED)
        val resolved = (parseSharedClip(next.toString()) as? LinkResult.Accepted)?.link
            ?.takeIf { it.platform == link.platform }
            ?: throw PublicAccessFailure(ClipError.SHARE_LINK)
        if (!isShort(resolved)) return resolved.url
        uri = URI(resolved.url)
    }
    throw PublicAccessFailure(ClipError.SHARE_LINK)
}
