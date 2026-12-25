package app.falseheat.clips

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

internal object ClipEngine {
    @Volatile private var ready = false

    @Synchronized private fun init(context: Context) {
        if (ready) return
        // The published wrapper's unverified online updater is not used. Install an exact,
        // checksum-pinned executable from the APK before initializing the bundled runtime.
        val dir = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}")
        check(dir.mkdirs() || dir.isDirectory)
        val dest = File(dir, YoutubeDL.ytdlpBin)
        fun digest(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!dest.isFile || digest(dest) != BuildConfig.ENGINE_SHA256) {
            val tmp = File(dir, "yt-dlp.verified.tmp")
            try {
                context.assets.open("yt-dlp").use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output); output.fd.sync() }
                }
                check(digest(tmp) == BuildConfig.ENGINE_SHA256)
                check(tmp.renameTo(dest))
            } finally { tmp.delete() }
        }
        YoutubeDL.getInstance().init(context.applicationContext)
        FFmpeg.getInstance().init(context.applicationContext)
        ready = true
    }

    suspend fun download(context: Context, record: ClipRecord, dir: File, update: (Int) -> Unit): DownloadedClip =
        runInterruptible(Dispatchers.IO) {
            try { init(context) } catch (e: Exception) { throw EngineFailure(e) }
            val validated = (parseSharedClip(record.link.url) as? LinkResult.Accepted)?.link
            require(validated == record.link)
            val url = resolvePublicInstagramShare(record.link)
            fun runDownload(progressive: Boolean) {
                val request = YoutubeDLRequest(url)
                formatOptions(record.quality, progressive).forEach { (key, value) ->
                    if (value == null) request.addOption(key) else request.addOption(key, value)
                }
                request.addOption("-o", File(dir, "video.%(ext)s").absolutePath)
                YoutubeDL.getInstance().execute(request, record.id, redirectErrorStream = false, callback = { progress, _, _ ->
                    if (progress.isFinite() && progress >= 0f) update(progress.toInt().coerceIn(0, 100))
                })
            }
            try { runDownload(false) } catch (error: Exception) {
                if (error is InterruptedException || error is YoutubeDL.CanceledException || !canRetryProgressive(error)) throw error
                // Only format/mux failures may fall back. Authentication and access failures never do.
                dir.listFiles()?.forEach { it.deleteRecursively() }
                runDownload(true)
            }

            val file = File(dir, "video.mp4")
            if (!file.isFile || file.length() <= 0 || file.length() > 500L * 1024 * 1024) throw NoPlayableVideo()
            val tracks = videoTracks(file) ?: throw NoPlayableVideo()
            if (tracks.audio) DownloadedClip(file, silent = false)
            else {
                // A video-only fallback is not silently treated as success. Confirm the extractor
                // explicitly exposes no audio-bearing rendition before offering a silent share.
                val request = YoutubeDLRequest(url)
                request.addOption("--ignore-config")
                request.addOption("--no-playlist")
                request.addOption("--skip-download")
                request.addOption("--dump-single-json")
                request.addOption("--socket-timeout", "20")
                val info = YoutubeDL.getInstance().execute(request, record.id, redirectErrorStream = false, callback = null).out
                if (!sourceExplicitlySilent(org.json.JSONObject(info.trim()))) throw NoPlayableVideo()
                DownloadedClip(file, silent = true)
            }
        }

    fun stop(id: String) {
        if (runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false))
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
    }
}

internal class EngineFailure(cause: Throwable) : Exception(cause)
internal class NoPlayableVideo : Exception()

internal data class DownloadedClip(val file: File, val silent: Boolean)
internal data class VideoTracks(val audio: Boolean)

internal fun videoTracks(file: File): VideoTracks? = runCatching {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        val mime = formats.mapNotNull { it.getString(MediaFormat.KEY_MIME) }
        val videoDuration = formats.filter { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            .mapNotNull { format -> if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else null }.maxOrNull()
        if (mime.none { it.startsWith("video/") } || videoDuration == null || videoDuration !in 1..600_000_000L) null
        else VideoTracks(mime.any { it.startsWith("audio/") })
    } finally { extractor.release() }
}.getOrNull()

internal fun hasVideoAndAudio(file: File): Boolean = videoTracks(file)?.audio == true

internal fun sourceExplicitlySilent(info: org.json.JSONObject): Boolean {
    val items = info.optJSONArray("formats")?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }
        ?.takeIf { it.isNotEmpty() } ?: listOf(info)
    return items.any { item -> item.optString("vcodec").let { it.isNotBlank() && it !in setOf("none", "unknown", "null") } } &&
        items.all { it.optString("acodec") == "none" }
}

private fun canRetryProgressive(error: Throwable): Boolean {
    val detail = error.message.orEmpty().lowercase(java.util.Locale.ROOT)
    if (classifyError(error) in setOf(ClipError.AUTH_REQUIRED, ClipError.BLOCKED, ClipError.NETWORK)) return false
    return listOf("requested format", "format is not available", "ffmpeg", "postprocessing", "merge", "remux").any(detail::contains)
}

/** A public Instagram share redirect is a normal HTTPS URL resolution; no cookies, login,
 * authorization headers, alternate clients, tokens or access workarounds. */
private fun resolvePublicInstagramShare(link: ClipLink): String {
    if (link.platform != ClipPlatform.INSTAGRAM || !link.url.contains("/share/")) return link.url
    var uri = java.net.URI(link.url)
    repeat(4) {
        if (uri.scheme != "https" || uri.host !in setOf("www.instagram.com", "instagram.com") || uri.userInfo != null || uri.port !in setOf(-1, 443))
            throw PublicAccessFailure(ClipError.BLOCKED)
        val connection = uri.toURL().openConnection() as java.net.HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.connectTimeout = 12_000
        connection.readTimeout = 15_000
        val code = try { connection.responseCode } catch (e: java.io.IOException) { connection.disconnect(); throw PublicAccessFailure(ClipError.NETWORK) }
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        if (code == 401) throw PublicAccessFailure(ClipError.AUTH_REQUIRED)
        if (code == 403 || code == 451) throw PublicAccessFailure(ClipError.BLOCKED)
        if (code !in 300..399 || location.isNullOrBlank()) throw PublicAccessFailure(ClipError.UNAVAILABLE)
        uri = uri.resolve(location)
        if (uri.path.orEmpty().contains("/accounts/login")) throw PublicAccessFailure(ClipError.AUTH_REQUIRED)
        val resolved = parseSharedClip(uri.toString()) as? LinkResult.Accepted
        if (resolved?.link?.platform == ClipPlatform.INSTAGRAM && !resolved.link.url.contains("/share/")) return resolved.link.url
    }
    throw PublicAccessFailure(ClipError.UNAVAILABLE)
}

internal class PublicAccessFailure(val reason: ClipError) : Exception()

internal fun classifyError(error: Throwable): ClipError {
    if (error is EngineFailure) return ClipError.ENGINE
    if (error is NoPlayableVideo) return ClipError.UNSUPPORTED
    if (error is PublicAccessFailure) return error.reason
    if (error is java.io.IOException || error is SecurityException) return ClipError.STORAGE
    val detail = error.message.orEmpty().lowercase(java.util.Locale.ROOT)
    return when {
        listOf("private", "sign in", "login", "authentication", "401", "age restricted").any(detail::contains) -> ClipError.AUTH_REQUIRED
        listOf("drm", "copyright", "forbidden", "403", "geo restricted", "blocked").any(detail::contains) -> ClipError.BLOCKED
        listOf("network", "connection", "timed out", "timeout", "resolve", "temporary", "429", "503").any(detail::contains) -> ClipError.NETWORK
        listOf("format", "no video", "no audio", "filter", "size").any(detail::contains) -> ClipError.UNSUPPORTED
        else -> ClipError.UNAVAILABLE
    }
}
