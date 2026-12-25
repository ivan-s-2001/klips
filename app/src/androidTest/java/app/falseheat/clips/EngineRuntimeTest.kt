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
        if (android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) == 16384L)
            assertTrue("16-KB emulator must test the actual checked derivative", BuildConfig.FFMPEG_WEBP_16K)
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
}
