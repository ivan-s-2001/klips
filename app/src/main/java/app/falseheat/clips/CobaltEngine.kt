package app.falseheat.clips

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class CobaltFailure(val reason:ClipError):Exception(reason.name)
internal object CobaltEngine {
    private const val LIMIT=500L*1024*1024
    private const val JSON_LIMIT=256*1024
    private val active=ConcurrentHashMap<String,HttpURLConnection>()
    fun stop(id:String){active.remove(id)?.disconnect()}
    private fun defaultConnection(url:URI)=url.toURL().openConnection() as HttpsURLConnection
    private fun configure(c:HttpsURLConnection)=c.apply{
        instanceFollowRedirects=false;useCaches=false;connectTimeout=20_000;readTimeout=20_000
        setRequestProperty("User-Agent","Klips Android")
        setRequestProperty("Accept-Encoding","identity")
    }
    private fun httpFailure(code:Int)=when(code){
        401,403->ClipError.AUTH_REQUIRED
        429,408,502,503,504->ClipError.NETWORK
        413->ClipError.UNSUPPORTED
        else->ClipError.COBALT_RESPONSE
    }
    private fun interrupted(){if(Thread.currentThread().isInterrupted)throw InterruptedException()}
    private fun permitted(ctx:Context,endpoint:CobaltEndpoint)=CobaltPrefs.selected(ctx)==endpoint&&hasConsent(ctx)
    internal fun finishFile(file:File,title:String?):DownloadedClip {
        if(!file.isFile||file.length() !in 1..LIMIT)throw NoPlayableVideo()
        val tracks=videoTracks(file)?:throw NoPlayableVideo()
        if(!tracks.audio)throw NoPlayableVideo() // Cobalt doesn't prove a source is explicitly silent.
        return DownloadedClip(file,false,title,tracks)
    }
    suspend fun download(context:Context,record:ClipRecord,dir:File,update:(Int)->Unit):DownloadedClip =
        downloadWithConnection(context,record,dir,update,::defaultConnection)
    /** Test seam uses only a generated synthetic fixture cert. Production
     * always uses Android's standard certificate/hostname verification.
     */
    internal suspend fun downloadWithConnection(context:Context,record:ClipRecord,dir:File,update:(Int)->Unit,
        factory:(URI)->HttpsURLConnection):DownloadedClip {
        val jobContext=currentCoroutineContext()
        return runInterruptible(Dispatchers.IO){
        val endpoint=record.cobaltEndpoint?.let { CobaltEndpoint.parse(it) }?:throw CobaltFailure(ClipError.COBALT_CONFIG)
        if(!permitted(context,endpoint))throw CobaltFailure(ClipError.COBALT_CONFIG)
        val payload=cobaltRequest(record.link,record.quality).toString().toByteArray(Charsets.UTF_8)
        val control=configure(factory(endpoint.uri));val id=record.id;active[id]=control
        val reply=try{
            interrupted()
            control.requestMethod="POST";control.doOutput=true
            control.setRequestProperty("Content-Type","application/json");control.setRequestProperty("Accept","application/json")
            control.setFixedLengthStreamingMode(payload.size);control.outputStream.use{it.write(payload)}
            val code=control.responseCode
            if(code !in 200..299)throw CobaltFailure(httpFailure(code))
            if(control.contentType.orEmpty().substringBefore(';').trim().lowercase(java.util.Locale.ROOT)!="application/json"||control.contentLengthLong>JSON_LIMIT)throw CobaltFailure(ClipError.COBALT_RESPONSE)
            val bytes=java.io.ByteArrayOutputStream()
            control.inputStream.use{input->val buf=ByteArray(8192);while(true){
                interrupted();val n=input.read(buf);if(n<0)break
                if(bytes.size()+n>JSON_LIMIT)throw CobaltFailure(ClipError.COBALT_RESPONSE)
                bytes.write(buf,0,n)
            }}
            val obj=try{JSONObject(bytes.toString(Charsets.UTF_8.name()))}catch(_:org.json.JSONException){throw CobaltFailure(ClipError.COBALT_RESPONSE)}
            cobaltResponse(endpoint,obj)
        }catch(e:IOException){jobContext.ensureActive();if(active[id]!==control)throw kotlinx.coroutines.CancellationException("Transfer canceled");interrupted();throw CobaltFailure(ClipError.NETWORK)}
        finally{active.remove(id,control);control.disconnect()}
        val media=when(reply){is CobaltReply.Media->reply;is CobaltReply.Failure->throw CobaltFailure(reply.error)}
        if(!permitted(context,endpoint))throw CobaltFailure(ClipError.COBALT_CONFIG)
        val file=File(dir,"video.mp4");val tmp=File(dir,"cobalt-download.tmp")
        if((file.exists()&&!file.delete())||(tmp.exists()&&!tmp.delete()))throw CobaltFailure(ClipError.STORAGE)
        val tunnel=configure(factory(media.tunnel));active[id]=tunnel
        try{
            tunnel.requestMethod="GET";tunnel.setRequestProperty("Accept","video/mp4, video/*;q=0.9, application/octet-stream;q=0.8")
            val code=tunnel.responseCode;if(code!=200)throw CobaltFailure(httpFailure(code))
            val mime=tunnel.contentType.orEmpty().substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
            if(!mime.startsWith("video/")&&mime!="application/octet-stream")throw NoPlayableVideo()
            val size=tunnel.contentLengthLong;if(size>LIMIT||size==0L)throw NoPlayableVideo()
            var count=0L
            val out=try{tmp.outputStream().buffered()}catch(_:IOException){throw CobaltFailure(ClipError.STORAGE)}
            out.use{o->tunnel.inputStream.use{input->val buf=ByteArray(64*1024);while(true){
                if(active[id]!==tunnel)throw kotlinx.coroutines.CancellationException("Transfer canceled")
                interrupted();val n=input.read(buf);if(n<0)break
                count+=n;if(count>LIMIT)throw NoPlayableVideo()
                try{o.write(buf,0,n)}catch(_:IOException){throw CobaltFailure(ClipError.STORAGE)}
                if(size>0)update((count*100/size).toInt().coerceIn(0,99))
            }}}
            if(count<=0||size>0&&count!=size)throw NoPlayableVideo()
            if(!tmp.renameTo(file))throw CobaltFailure(ClipError.STORAGE)
            finishFile(file,media.title)
        }catch(e:IOException){jobContext.ensureActive();if(active[id]!==tunnel)throw kotlinx.coroutines.CancellationException("Transfer canceled");interrupted();throw CobaltFailure(ClipError.NETWORK)}
        finally{active.remove(id,tunnel);tunnel.disconnect();tmp.delete()}
        }
    }
}
