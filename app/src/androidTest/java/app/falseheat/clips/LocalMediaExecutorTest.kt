package app.falseheat.clips
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URI
import java.util.UUID

/** Actual Android MediaExtractor and source-built FFmpeg on our own synthetic
 * tone/video fragments. The fixture byte source never contacts any platform. */
@RunWith(AndroidJUnit4::class)
class LocalMediaExecutorTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val assets=InstrumentationRegistry.getInstrumentation().context.assets
    private fun data(name:String)=assets.open(name).use{it.readBytes()}
    private fun format(id:String,vc:String,ac:String,ext:String="mp4")=
        LocalMediaFormat(id,URI("https://fixture.googlevideo.com/$id"),ext,vc,ac,90,15.0,100.0,null)

    @Test fun ownProgressiveAndActualNativeSeparateMuxContainBothTracks()=runBlocking{
        assertEquals(BuildConfig.ENGINE_VERSION,ClipEngine.runtimeVersion(context))
        val files=mapOf("progressive" to data("test-tone.mp4"),
            "video" to (data("dash/init-stream0.m4s")+data("dash/chunk-stream0-00001.m4s")),
            "audio" to (data("dash/init-stream1.m4s")+data("dash/chunk-stream1-00001.m4s")+data("dash/chunk-stream1-00002.m4s")))
        val fixture=object:LocalMediaBytes{
            override fun fetch(platform:ClipPlatform,address:URI,target:File,limit:Long,id:String,progress:(Int)->Unit):Long{
                assertEquals(ClipPlatform.YOUTUBE,platform)
                assertEquals("fixture.googlevideo.com",address.host)
                val bytes=requireNotNull(files[address.path.removePrefix("/")])
                assertTrue(bytes.size<=limit);target.writeBytes(bytes);progress(100);return bytes.size.toLong()
            }
        }
        val executor=LocalMediaExecutor(fixture)
        val parent=File(context.cacheDir,"local-plan-test-${UUID.randomUUID()}").apply{mkdirs()}
        try{
            val plans=listOf(LocalMediaPlan.Progressive(format("progressive","avc1","mp4a")),
                LocalMediaPlan.Separate(format("video","avc1","none"),format("audio","none","mp4a","m4a")))
            plans.forEachIndexed{i,plan->
                val dir=File(parent,i.toString()).apply{mkdirs()}
                val marks=mutableListOf<Int>()
                val result=requireNotNull(executor.execute(plan,ClipPlatform.YOUTUBE,UUID.randomUUID().toString(),dir,"Own synthetic fixture"){marks+=it})
                assertTrue(hasVideoAndAudio(result.file));assertFalse(result.silent)
                assertEquals("Own synthetic fixture",result.title)
                assertTrue(marks.zipWithNext().all{(a,b)->b>=a})
                assertEquals(97,marks.last())
                assertEquals(listOf("video.mp4"),dir.list()?.toList())
            }
        }finally{parent.deleteRecursively()}
    }

    @Test fun accessRefusedAndCanceledLocalTransferNeverPublishOrLeavePartialFile(){
        val dir=File(context.cacheDir,"local-cancel-test-${UUID.randomUUID()}").apply{mkdirs()}
        val fixture=object:LocalMediaBytes{
            override fun fetch(platform:ClipPlatform,address:URI,target:File,limit:Long,id:String,progress:(Int)->Unit):Long{
                target.writeBytes(byteArrayOf(1,2,3));throw InterruptedException()
            }
        }
        try{
            val executor=LocalMediaExecutor(fixture)
            try{executor.execute(LocalMediaPlan.Progressive(format("progressive","avc1","mp4a")),ClipPlatform.YOUTUBE,UUID.randomUUID().toString(),dir,null){};fail("Cancellation must propagate")}
            catch(_:InterruptedException){}
            assertTrue(dir.list().orEmpty().isEmpty())
            try{executor.execute(LocalMediaPlan.Unavailable(ClipError.BLOCKED),ClipPlatform.YOUTUBE,UUID.randomUUID().toString(),dir,null){};fail("Access failure must propagate")}
            catch(e:LocalFetchFailure){assertEquals(ClipError.BLOCKED,e.reason)}
            try{PlatformMediaBytes.fetch(ClipPlatform.YOUTUBE,URI("https://127.0.0.1/never-request"),File(dir,"forbidden.mp4"),1024,UUID.randomUUID().toString()){};fail("Private destination must be rejected before network")}
            catch(e:LocalFetchFailure){assertEquals(ClipError.BLOCKED,e.reason)}
            assertTrue(dir.list().orEmpty().isEmpty())
        }finally{dir.deleteRecursively()}
    }
    /** Actual TLS stream with a disposable CI certificate and own fixture.
     * Test-only destination policy, no production override or public video. */
    @Test fun actualOwnTlsBytesRedirectSizeAndCancellation()=runBlocking{
        assertTrue(BuildConfig.DEBUG)
        val cert=assets.open("cobalt-test.pem").use{CertificateFactory.getInstance("X.509").generateCertificate(it)}
        val ks=KeyStore.getInstance(KeyStore.getDefaultType()).apply{load(null,null);setCertificateEntry("fixture",cert)}
        val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply{init(ks)}
        val ssl=SSLContext.getInstance("TLS").apply{init(null,tm.trustManagers,null)}
        val touched=java.util.Collections.synchronizedList(mutableListOf<String>())
        val fetcher=BoundedMediaFetcher(
            allowAddress={_,raw->runCatching{URI(raw)}.getOrNull()?.takeIf{it.scheme=="https"&&it.host=="10.0.2.2"&&it.port==19276&&it.rawUserInfo==null}},
            publicDestination={uri->uri.host=="10.0.2.2"&&uri.port==19276},
            connectionFactory={uri->
                require(uri.host=="10.0.2.2"&&uri.port==19276)
                touched+=uri.toString()
                (uri.toURL().openConnection() as HttpsURLConnection).apply{sslSocketFactory=ssl.socketFactory}
            }
        )
        val dir=File(context.cacheDir,"local-tls-test-${UUID.randomUUID()}").apply{mkdirs()}
        fun url(path:String)=URI("https://10.0.2.2:19276/$path")
        try{
            val target=File(dir,"normal.mp4")
            val marks=mutableListOf<Int>()
            withContext(Dispatchers.IO){fetcher.fetch(ClipPlatform.YOUTUBE,url("direct-redirect"),target,LOCAL_MEDIA_LIMIT,UUID.randomUUID().toString()){marks+=it}}
            assertTrue(hasVideoAndAudio(target));assertTrue(marks.isNotEmpty())
            assertEquals(2,touched.size);assertTrue(touched.last().contains("/tunnel?fixture=normal"))
            val invalid=File(dir,"invalid.mp4")
            try{
                withContext(Dispatchers.IO){fetcher.fetch(ClipPlatform.YOUTUBE,url("direct-cross"),invalid,LOCAL_MEDIA_LIMIT,UUID.randomUUID().toString()){}}
                fail("Cross-origin redirect must not be fetched")
            }catch(e:LocalFetchFailure){assertEquals(ClipError.BLOCKED,e.reason)}
            assertFalse(invalid.exists());assertEquals(3,touched.size)
            try{
                withContext(Dispatchers.IO){fetcher.fetch(ClipPlatform.YOUTUBE,url("tunnel?fixture=normal"),invalid,100,UUID.randomUUID().toString()){}}
                fail("Oversize content must be refused")
            }catch(e:LocalFetchFailure){assertEquals(ClipError.SIZE_LIMIT,e.reason)}
            assertFalse(invalid.exists())
            val active=CompletableDeferred<Unit>();val id=UUID.randomUUID().toString()
            val task=async(Dispatchers.IO){runInterruptible{fetcher.fetch(ClipPlatform.YOUTUBE,url("tunnel?fixture=slow"),invalid,LOCAL_MEDIA_LIMIT,id){active.complete(Unit)}}}
            try{withTimeout(20_000){active.await()};task.cancel();fetcher.stop(id);task.join();assertFalse(invalid.exists())}
            finally{task.cancel();fetcher.stop(id);task.join()}
        }finally{dir.deleteRecursively()}
    }

}
