package app.falseheat.clips
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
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
}
