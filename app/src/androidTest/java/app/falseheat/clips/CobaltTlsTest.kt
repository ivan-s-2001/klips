package app.falseheat.clips
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URI
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

@RunWith(AndroidJUnit4::class)
class CobaltTlsTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val endpoint=requireNotNull(CobaltEndpoint.parse("https://10.0.2.2:19276/"))
    private fun factory():(URI)->HttpsURLConnection{
        val cert=InstrumentationRegistry.getInstrumentation().context.assets.open("cobalt-test.pem").use{
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val ks=KeyStore.getInstance(KeyStore.getDefaultType()).apply{load(null,null);setCertificateEntry("fixture",cert)}
        val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply{init(ks)}
        val ssl=SSLContext.getInstance("TLS").apply{init(null,tm.trustManagers,null)}
        return { uri ->
            require(uri.host=="10.0.2.2"&&uri.port==19276)
            (uri.toURL().openConnection() as HttpsURLConnection).apply{sslSocketFactory=ssl.socketFactory}
        }
    }
    private fun record(shortcode:String):ClipRecord{
        val link=(parseSharedClip("https://www.instagram.com/reel/$shortcode/") as LinkResult.Accepted).link
        return ClipRecord(UUID.randomUUID().toString(),link,Quality.HD,ClipState.ACTIVE,-1,0,0,null,null,null,cobaltEndpoint=endpoint.value)
    }
    @Test fun actualHttpsCobaltTunnelStoresSyntheticVideoAndAudio()=runBlocking{
        assertTrue(BuildConfig.DEBUG);saveConsent(context,true);assertTrue(CobaltPrefs.save(context,endpoint,true))
        val row=record("CobaltFixture123");val dir=File(context.cacheDir,"cobalt-fixture-${row.id}").apply{mkdirs()}
        try{
            val progress=mutableListOf<Int>()
            val clip=withTimeout(35_000){CobaltEngine.downloadWithConnection(context,row,dir,{progress+=it},factory())}
            assertEquals("synthetic-fixture",clip.title);assertFalse(clip.silent)
            assertTrue(hasVideoAndAudio(clip.file));assertTrue(progress.isNotEmpty())
            assertFalse(File(dir,"cobalt-download.tmp").exists())
            CobaltPrefs.disable(context)
            val denied=runCatching{CobaltEngine.downloadWithConnection(context,row,dir,{},factory())}.exceptionOrNull()
            assertTrue(denied is CobaltFailure&&denied.reason==ClipError.COBALT_CONFIG)
        }finally{CobaltEngine.stop(row.id);CobaltPrefs.disable(context);saveConsent(context,false);dir.deleteRecursively()}
    }
    @Test fun actualSlowHttpsTunnelCanBeCanceledWithoutPartialVideo()=runBlocking{
        assertTrue(BuildConfig.DEBUG);saveConsent(context,true);assertTrue(CobaltPrefs.save(context,endpoint,true))
        val row=record("CobaltCancel123");val dir=File(context.cacheDir,"cobalt-cancel-${row.id}").apply{mkdirs()}
        val active=CompletableDeferred<Unit>()
        val task=async { CobaltEngine.downloadWithConnection(context,row,dir,{active.complete(Unit)},factory()) }
        try{
            withTimeout(20_000){active.await()}
            task.cancel();CobaltEngine.stop(row.id);task.join()
            assertFalse(File(dir,"video.mp4").exists());assertFalse(File(dir,"cobalt-download.tmp").exists())
        }finally{task.cancel();CobaltEngine.stop(row.id);task.join();CobaltPrefs.disable(context);saveConsent(context,false);dir.deleteRecursively()}
    }
}
