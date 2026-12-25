package app.falseheat.clips

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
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
        // The source-recompiled wrapper has no online updater. Install an exact,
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
        ready = true
    }

    suspend fun runtimeVersion(context: Context): String = runInterruptible(Dispatchers.IO) {
        init(context)
        val request = YoutubeDLRequest(emptyList<String>())
        request.addOption("--version")
        YoutubeDL.getInstance().execute(request, processId = "00000000-0000-0000-0000-000000000001", redirectErrorStream = false, callback = null).out.trim()
    }

    suspend fun download(context: Context, record: ClipRecord, dir: File, update: (Int) -> Unit): DownloadedClip {
        if(record.cobaltEndpoint!=null)return CobaltEngine.download(context,record,dir,update)
        return runInterruptible(Dispatchers.IO) {
            try { init(context) } catch (e: Exception) { throw EngineFailure(e) }
            val validated = (parseSharedClip(record.link.url) as? LinkResult.Accepted)?.link
            require(validated == record.link)
            val url = resolvePublicShare(record.link)
            // Local recovery path inspired by Cobalt; only format/merge failures
            // reach it. Normal local downloads remain unchanged. No access bypass.
            fun tryLocalPlan():DownloadedClip? {
            val metadata = try {
                val request=YoutubeDLRequest(url)
                request.addOption("--ignore-config")
                request.addOption("--no-playlist")
                request.addOption("--skip-download")
                request.addOption("--dump-single-json")
                request.addOption("--socket-timeout","20")
                request.addOption("--retries","1")
                val json=YoutubeDL.getInstance().execute(request,record.id,redirectErrorStream=false,callback=null).out
                if(json.length>8*1024*1024)null else runCatching{org.json.JSONObject(json.trim())}.getOrNull()
            } catch(error:Exception){
                if(error is InterruptedException||error is YoutubeDL.CanceledException||!canRetryProgressive(error))throw error
                null
            }
            if(metadata!=null){
                val title=metadata.optString("title").filter{!it.isISOControl()}.take(160).trim().takeIf{it.isNotBlank()}
                val plan=localMediaPlan(record.link.platform,record.quality,metadata)
                val planned=try{LocalMediaExecutor().execute(plan,record.link.platform,record.id,dir,title,update)}
                catch(error:Exception){
                    if(error is InterruptedException||error is YoutubeDL.CanceledException||error is LocalFetchFailure)throw error
                    if(error !is NoPlayableVideo&&!canRetryProgressive(error))throw error
                    // Format incompatibility only; existing local extractor remains
                    // the permitted fallback and never bypasses access failures.
                    dir.listFiles()?.forEach{it.deleteRecursively()}
                    null
                }
                if(planned!=null)return planned
            }
                return null
            }
            fun runDownload(progressive: Boolean) {
                val request = YoutubeDLRequest(url)
                formatOptions(record.quality, progressive).forEach { (key, value) ->
                    if (value == null) request.addOption(key) else request.addOption(key, value)
                }
                request.addOption("-o", File(dir, "video.%(ext)s").absolutePath)
                request.addOption("--no-simulate")
                request.addOption("--progress")
                request.addCommands(listOf("--print-to-file", "after_move:%(title)j", File(dir, "title.json").absolutePath))
                YoutubeDL.getInstance().execute(request, record.id, redirectErrorStream = false, callback = { progress, _, _ ->
                    if (progress.isFinite() && progress >= 0f) update(progress.toInt().coerceIn(0, 100))
                })
            }
            try { runDownload(false) } catch (error: Exception) {
                if (error is InterruptedException || error is YoutubeDL.CanceledException || !canRetryProgressive(error)) throw error
                // Only format/mux failures may fall back. Authentication and access failures never do.
                dir.listFiles()?.forEach { it.deleteRecursively() }
                val planned=tryLocalPlan()
                if(planned!=null)return@runInterruptible planned
                runDownload(true)
            }

            val file = File(dir, "video.mp4")
            if (!file.isFile || file.length() <= 0 || file.length() > 500L * 1024 * 1024) throw NoPlayableVideo()
            val tracks = videoTracks(file) ?: throw NoPlayableVideo()
            val title = runCatching {
                val line = File(dir, "title.json").bufferedReader().use { it.readLine() }.orEmpty()
                (org.json.JSONTokener(line).nextValue() as? String)?.filter { !it.isISOControl() }?.take(160)?.trim()?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (tracks.audio) DownloadedClip(file, silent = false, title = title, tracks = tracks)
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
                DownloadedClip(file, silent = true, title = title, tracks = tracks)
            }
        }
    }

    fun stop(id: String) {
        PlatformMediaBytes.stop(id)
        CobaltEngine.stop(id)
        if (runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false))
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
    }
}

internal class EngineFailure(cause: Throwable) : Exception(cause)
internal class NoPlayableVideo : Exception()

internal data class DownloadedClip(val file: File, val silent: Boolean, val title: String?, val tracks: VideoTracks)
internal data class VideoTracks(val audio: Boolean, val durationSeconds: Int, val width: Int, val height: Int)

internal fun videoTracks(file: File): VideoTracks? = runCatching {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        val mime = formats.mapNotNull { it.getString(MediaFormat.KEY_MIME) }
        val videoDuration = formats.filter { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            .mapNotNull { format -> if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else null }.maxOrNull()
        val videoFormat = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        if (videoFormat == null || videoDuration == null || videoDuration !in 1..600_000_000L) null
        else {
            val width = if (videoFormat.containsKey(MediaFormat.KEY_WIDTH)) videoFormat.getInteger(MediaFormat.KEY_WIDTH) else 0
            val height = if (videoFormat.containsKey(MediaFormat.KEY_HEIGHT)) videoFormat.getInteger(MediaFormat.KEY_HEIGHT) else 0
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) videoFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
            val swap = rotation % 180 != 0
            VideoTracks(mime.any { it.startsWith("audio/") }, ((videoDuration + 999_999) / 1_000_000).toInt(),
                if (swap) height else width, if (swap) width else height)
        }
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

internal fun classifyError(error: Throwable): ClipError {
    if (android.os.Build.VERSION.SDK_INT >= 31 && error is android.app.ForegroundServiceStartNotAllowedException)
        return ClipError.BACKGROUND_START
    if (error is LocalFetchFailure) return error.reason
    if (error is CobaltFailure) return error.reason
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
