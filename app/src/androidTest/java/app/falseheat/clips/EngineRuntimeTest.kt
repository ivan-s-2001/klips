package app.falseheat.clips

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class EngineRuntimeTest {
    @Test fun pinnedRuntimeDownloadsSyntheticOwnVideoWithAudio() = runBlocking {
        downloadFixture(false)
    }

    @Test fun pinnedRuntimeMergesSeparateSyntheticVideoAndAudio() = runBlocking {
        downloadFixture(true)
    }

    private suspend fun downloadFixture(dash: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(BuildConfig.ENGINE_VERSION, ClipEngine.runtimeVersion(context))
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val files = if (dash) assets.list("dash")!!.associate { name ->
            "/dash/$name" to assets.open("dash/$name").use { it.readBytes() }
        } else mapOf("/fixture.mp4" to assets.open("test-tone.mp4").use { it.readBytes() })
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val closed = AtomicBoolean(false)
        val thread = Thread {
            while (!closed.get()) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val first = reader.readLine().orEmpty()
                        while (reader.readLine()?.isNotEmpty() == true) { /* request headers */ }
                        val out = socket.getOutputStream()
                        val path = first.split(" ").getOrNull(1)?.substringBefore("?")
                        val fixture = path?.let { files[it] }
                        if (fixture == null) {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        } else {
                            val mime = if (path.endsWith(".mpd")) "application/dash+xml" else "video/mp4"
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: $mime\r\nContent-Length: ${fixture.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            if (!first.startsWith("HEAD ")) out.write(fixture)
                        }
                        out.flush()
                    }
                } catch (_: Exception) { if (closed.get()) break }
            }
        }.apply { isDaemon = true; start() }
        val directory = File(context.cacheDir, "android-engine-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            // This local HTTP address exists in instrumented tests only, never production link validation.
            val path = if (dash) "/dash/clip.mpd" else "/fixture.mp4"
            val req = YoutubeDLRequest("http://127.0.0.1:${server.localPort}$path")
            formatOptions(Quality.AUTO).forEach { (key, value) ->
                if (value == null) req.addOption(key) else req.addOption(key, value)
            }
            req.addOption("-o", File(directory, "video.%(ext)s").absolutePath)
            withContext(Dispatchers.IO) {
                val response = YoutubeDL.getInstance().execute(req, UUID.randomUUID().toString(), redirectErrorStream = false, callback = null)
                assertEquals(0, response.exitCode)
                if (dash) assertTrue(response.out, response.out.contains("[Merger]"))
            }
            assertTrue(hasVideoAndAudio(File(directory, "video.mp4")))
        } finally {
            closed.set(true); server.close(); thread.join(2000); directory.deleteRecursively()
        }
    }
    @Test fun sourceBuiltNativeDependenciesRunInsideAndroid() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(BuildConfig.ENGINE_VERSION, ClipEngine.runtimeVersion(ctx))
        val layout = com.yausername.youtubedl_android.RuntimeArchive.layout(ctx)
        val packages = File(File(ctx.noBackupFilesDir, YoutubeDL.baseName), "packages")
        val py = File(packages, "python-" + layout.getJSONObject("libpython.zip.so").getString("sha256").take(16) + "/usr")
        val fm = File(packages, "ffmpeg-" + layout.getJSONObject("libffmpeg.zip.so").getString("sha256").take(16) + "/usr")
        val bin = File(ctx.applicationInfo.nativeLibraryDir)
        fun native(name: String, vararg args: String): String {
            val command = listOf(File(bin, name).absolutePath) + args
            val process = ProcessBuilder(command).redirectErrorStream(true).apply {
                environment()["LD_LIBRARY_PATH"] = File(py, "lib").absolutePath + ":" + File(fm, "lib").absolutePath
                environment()["PYTHONHOME"] = py.absolutePath
                environment()["PYTHONNOUSERSITE"] = "1"
                environment().remove("PYTHONPATH")
                environment()["SSL_CERT_FILE"] = File(py, "etc/tls/cert.pem").absolutePath
                environment()["OPENSSL_CONF"] = File(py, "etc/tls/openssl.cnf").absolutePath
                environment()["OPENSSL_MODULES"] = File(py, "lib/ossl-modules").absolutePath
                environment()["TMPDIR"] = ctx.cacheDir.absolutePath
            }.start()
            try {
                assertTrue("$name timed out", process.waitFor(25, java.util.concurrent.TimeUnit.SECONDS))
                val output = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals("$name exit; output: $output", 0, process.exitValue())
                return output
            } finally { if (process.isAlive) process.destroyForcibly() }
        }
        withContext(Dispatchers.IO) {
            val python = native("libpython.so", "-c",
                "import ssl, sqlite3, ctypes, zlib, bz2, lzma, readline, _curses, mutagen; " +
                "from Cryptodome.Cipher import AES; " +
                "assert len(AES.new(bytes(16), AES.MODE_ECB).encrypt(bytes(16))) == 16; " +
                "assert sqlite3.connect(':memory:').execute('select 1').fetchone() == (1,); " +
                "assert ssl.create_default_context().cert_store_stats()['x509_ca'] > 0; " +
                "print('NATIVE PYTHON SSL SQLITE CRYPTO OK')")
            assertTrue(python, python.contains("NATIVE PYTHON SSL SQLITE CRYPTO OK"))
            assertTrue(native("libqjs.so", "-e", "if (6 * 7 !== 42) throw Error('math'); console.log('NATIVE QJS OK');").contains("NATIVE QJS OK"))
            assertTrue(native("libffmpeg.so", "-version").contains("ffmpeg version 7.1.1"))
            assertTrue(native("libffprobe.so", "-version").contains("ffprobe version 7.1.1"))
        }
    }

    @Test fun cancelsActiveSyntheticDownload() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(BuildConfig.ENGINE_VERSION, ClipEngine.runtimeVersion(ctx))
        val fixture = InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { it.readBytes() }
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val streaming = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val finished = java.util.concurrent.CountDownLatch(1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val writer = Thread {
            try {
                while (!server.isClosed) {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val first = reader.readLine().orEmpty()
                        while (reader.readLine()?.isNotEmpty() == true) { }
                        val out = socket.getOutputStream()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: ${fixture.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        if (!first.startsWith("HEAD ")) {
                            out.write(fixture, 0, minOf(fixture.size, 32))
                            out.flush()
                            streaming.countDown()
                            release.await(20, java.util.concurrent.TimeUnit.SECONDS)
                        }
                    }
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
        val work = File(ctx.cacheDir, "cancel-${UUID.randomUUID()}").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val request = YoutubeDLRequest("http://127.0.0.1:${server.localPort}/fixture.mp4")
        formatOptions(Quality.AUTO).forEach { (key, value) ->
            if (value == null) request.addOption(key) else request.addOption(key, value)
        }
        request.addOption("-o", File(work, "video.%(ext)s").absolutePath)
        val worker = Thread {
            try { YoutubeDL.getInstance().execute(request, id, redirectErrorStream = false, callback = null) }
            catch (e: Throwable) { failure.set(e) }
            finally { finished.countDown() }
        }.apply { isDaemon = true; start() }
        try {
            assertTrue("native download did not start", streaming.await(20, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("active process must be cancellable", YoutubeDL.getInstance().destroyProcessById(id))
            assertTrue("canceled process not finished", finished.await(10, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("unexpected cancellation result: ${failure.get()}", failure.get() is YoutubeDL.CanceledException)
            assertFalse(YoutubeDL.getInstance().destroyProcessById(id))
        } finally {
            YoutubeDL.getInstance().destroyProcessById(id)
            release.countDown(); server.close(); writer.join(2000); worker.join(2000); work.deleteRecursively()
        }
    }

}
