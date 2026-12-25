/*
 * Adapted from yausername/youtubedl-android, GPL-3.0-or-later.
 * Pinned original d725d5c9a18c3a99a13ee0308bf78275dc310760,
 * YoutubeDL.kt blob d9ba6c380496c1f023f8fd08e5fe1934fb679d4e.
 * Klips: self-built ARM64 runtime, no binary updater or old embedded zipapp,
 * hash-based extraction, relocated TLS configuration, no shell process IDs.
 * See licenses/SELFBUILT-WRAPPER.md for source and changes.
 */
package com.yausername.youtubedl_android

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

object YoutubeDL {
    private var initialized = false
    private lateinit var pythonPath: File
    private lateinit var ffmpegPath: File
    private lateinit var quickJsPath: File
    private lateinit var ytdlpPath: File
    private lateinit var binDir: File
    private lateinit var pythonHome: File
    private lateinit var libraryPath: String
    private lateinit var tempDir: File
    private val idProcessMap = ConcurrentHashMap<String, Process>()

    @Synchronized
    @Throws(YoutubeDLException::class)
    fun init(appContext: Context) {
        if (initialized) return
        val baseDir = File(appContext.noBackupFilesDir, baseName)
        check(baseDir.mkdirs() || baseDir.isDirectory)
        val packagesDir = File(baseDir, "packages")
        binDir = File(appContext.applicationInfo.nativeLibraryDir)
        pythonPath = File(binDir, "libpython.so")
        ffmpegPath = File(binDir, "libffmpeg.so")
        quickJsPath = File(binDir, "libqjs.so")
        val layout = RuntimeArchive.layout(appContext)
        val exec = layout.getJSONObject("executables")
        for (file in listOf(pythonPath, ffmpegPath, quickJsPath, File(binDir, "libffprobe.so"))) {
            RuntimeArchive.verifyExecutable(file, exec.getString(file.name))
        }
        val pythonDir = RuntimeArchive.install(packagesDir, binDir, layout, "python", "libpython.zip.so",
            listOf("usr/lib/libpython3.12.so.1.0", "usr/lib/python3.12/encodings/__init__.py", "usr/etc/tls/cert.pem", "usr/etc/tls/openssl.cnf"))
        val ffmpegDir = RuntimeArchive.install(packagesDir, binDir, layout, "ffmpeg", "libffmpeg.zip.so",
            listOf("usr/lib/libavformat.so.61", "usr/lib/libandroid-glob.so"))
        ytdlpPath = File(File(baseDir, ytdlpDirName), ytdlpBin)
        // ClipEngine installs and verifies the pinned app asset before init.
        // Never install a dormant upstream zipapp and never fetch an updater.
        check(ytdlpPath.isFile)
        pythonHome = File(pythonDir, "usr")
        libraryPath = File(pythonHome, "lib").absolutePath + ":" + File(ffmpegDir, "usr/lib").absolutePath
        tempDir = appContext.cacheDir
        initialized = true
    }

    class CanceledException : Exception()

    fun destroyProcessById(id: String): Boolean {
        val p = idProcessMap.remove(id) ?: return false
        p.destroyForcibly()
        return true
    }

    @JvmOverloads
    @Throws(YoutubeDLException::class, InterruptedException::class, CanceledException::class)
    fun execute(
        request: YoutubeDLRequest,
        processId: String? = null,
        redirectErrorStream: Boolean = false,
        callback: ((Float, Long, String) -> Unit)? = null
    ): YoutubeDLResponse {
        check(initialized) { "instance not initialized" }
        if (processId != null && idProcessMap.containsKey(processId)) throw YoutubeDLException("Process ID already exists")
        if (!request.hasOption("--cache-dir")) request.addOption("--no-cache-dir")
        request.addOption("--js-runtimes", "quickjs:${quickJsPath.absolutePath}")
        request.addOption("--ffmpeg-location", ffmpegPath.absolutePath)
        val command = listOf(pythonPath.absolutePath, ytdlpPath.absolutePath) + request.buildCommand()
        val builder = ProcessBuilder(command).redirectErrorStream(redirectErrorStream)
        builder.environment().apply {
            this["LD_LIBRARY_PATH"] = libraryPath
            this["SSL_CERT_FILE"] = File(pythonHome, "etc/tls/cert.pem").absolutePath
            this["OPENSSL_CONF"] = File(pythonHome, "etc/tls/openssl.cnf").absolutePath
            this["OPENSSL_MODULES"] = File(pythonHome, "lib/ossl-modules").absolutePath
            this["PATH"] = (System.getenv("PATH") ?: "/system/bin") + ":" + binDir.absolutePath
            this["PYTHONHOME"] = pythonHome.absolutePath
            this["PYTHONNOUSERSITE"] = "1"
            remove("PYTHONPATH")
            this["HOME"] = pythonHome.absolutePath
            this["TMPDIR"] = tempDir.absolutePath
        }
        val start = System.currentTimeMillis()
        val process = try { builder.start() } catch (e: IOException) { throw YoutubeDLException(e) }
        if (processId != null && idProcessMap.putIfAbsent(processId, process) != null) {
            process.destroyForcibly()
            throw YoutubeDLException("Process ID already exists")
        }
        val outBuffer = StringBuffer()
        val errBuffer = StringBuffer()
        val stdout = StreamProcessExtractor(outBuffer, process.inputStream, callback)
        val stderr = StreamGobbler(errBuffer, process.errorStream)
        try {
            stdout.join()
            stderr.join()
            val exitCode = process.waitFor()
            if (processId != null && idProcessMap[processId] !== process) throw CanceledException()
            val out = outBuffer.toString()
            val err = errBuffer.toString()
            val ignoreErrors = request.hasOption("--dump-json") && out.isNotEmpty() && request.hasOption("--ignore-errors")
            if (exitCode != 0 && !ignoreErrors) throw YoutubeDLException(err.ifBlank { "yt-dlp exit code $exitCode" })
            return YoutubeDLResponse(command, exitCode, System.currentTimeMillis() - start, out, err)
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            throw e
        } finally {
            if (processId != null) idProcessMap.remove(processId, process)
            if (process.isAlive) process.destroyForcibly()
        }
    }

    const val baseName = "youtubedl-android"
    const val ytdlpDirName = "yt-dlp"
    const val ytdlpBin = "yt-dlp"
    @JvmStatic fun getInstance() = this
}
