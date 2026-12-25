package app.falseheat.clips

import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

internal class LocalFetchFailure(val reason:ClipError):Exception()

/** Fixed local byte-transfer boundary. Tests may supply an owned synthetic
 * stream implementation; there is no user-configurable proxy or arbitrary URL
 * transport in the shipped application. */
internal interface LocalMediaBytes {
    fun fetch(platform:ClipPlatform,address:URI,target:File,limit:Long,id:String,progress:(Int)->Unit):Long
}

private fun publicAddress(address:InetAddress):Boolean {
    if(address.isAnyLocalAddress||address.isLoopbackAddress||address.isLinkLocalAddress||
        address.isSiteLocalAddress||address.isMulticastAddress)return false
    val b=address.address.map{it.toInt()and 255}
    if(b.size==4){
        if(b[0]==0||b[0]>=224||b[0]==127||b[0]==100&&b[1] in 64..127||b[0]==198&&b[1] in 18..19)return false
        if(b[0]==192&&b[1]==0&&b[2] in setOf(0,2)||b[0]==198&&b[1]==51&&b[2]==100||b[0]==203&&b[1]==0&&b[2]==113)return false
    }else if(b.size==16){
        if((b[0] and 0xfe)==0xfc)return false
        if(b.take(10).all{it==0}&&b[10]==255&&b[11]==255)return publicAddress(InetAddress.getByAddress(address.address.copyOfRange(12,16)))
    }
    return true
}

internal class BoundedMediaFetcher(
    private val allowAddress:(ClipPlatform,String)->URI?,
    private val publicDestination:(URI)->Boolean,
    private val connectionFactory:(URI)->HttpURLConnection
):LocalMediaBytes {
    private val active=ConcurrentHashMap<String,HttpURLConnection>()
    fun stop(id:String){active.remove(id)?.disconnect()}

    override fun fetch(platform:ClipPlatform,address:URI,target:File,limit:Long,id:String,progress:(Int)->Unit):Long {
        require(limit in 1..LOCAL_MEDIA_LIMIT)
        require(runCatching{java.util.UUID.fromString(id).toString()==id}.getOrDefault(false))
        var next=allowAddress(platform,address.toString())?:throw LocalFetchFailure(ClipError.BLOCKED)
        val seen=mutableSetOf<URI>()
        try {
            repeat(5) {
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                if(!seen.add(next))throw LocalFetchFailure(ClipError.UNAVAILABLE)
                val permitted=try{publicDestination(next)}catch(_:IOException){throw LocalFetchFailure(ClipError.NETWORK)}
                if(!permitted)throw LocalFetchFailure(ClipError.BLOCKED)
                val connection=connectionFactory(next)
                connection.instanceFollowRedirects=false
                connection.requestMethod="GET"
                connection.connectTimeout=12000
                connection.readTimeout=15000
                connection.useCaches=false
                connection.setRequestProperty("Accept-Encoding","identity")
                if(active.putIfAbsent(id,connection)!=null){connection.disconnect();throw LocalFetchFailure(ClipError.ENGINE)}
                try{
                    val status=connection.responseCode
                    if(status in setOf(301,302,303,307,308)){
                        val location=connection.getHeaderField("Location")?.takeIf{it.length<=8192}
                            ?:throw LocalFetchFailure(ClipError.UNAVAILABLE)
                        val resolved=runCatching{next.resolve(URI(location))}.getOrNull()
                            ?:throw LocalFetchFailure(ClipError.UNAVAILABLE)
                        next=allowAddress(platform,resolved.toString())?:throw LocalFetchFailure(ClipError.BLOCKED)
                    }else{
                        when(status){
                            200->Unit
                            401->throw LocalFetchFailure(ClipError.AUTH_REQUIRED)
                            403,451->throw LocalFetchFailure(ClipError.BLOCKED)
                            404,410->throw LocalFetchFailure(ClipError.UNAVAILABLE)
                            429,500,502,503,504->throw LocalFetchFailure(ClipError.NETWORK)
                            else->throw LocalFetchFailure(ClipError.UNAVAILABLE)
                        }
                        val encoding=connection.getHeaderField("Content-Encoding").orEmpty()
                        if(encoding.isNotBlank()&&!encoding.equals("identity",true))throw LocalFetchFailure(ClipError.UNSUPPORTED)
                        val type=connection.contentType.orEmpty().lowercase(java.util.Locale.ROOT)
                        if(type.startsWith("text/")||type.contains("json")||type.contains("xml")||type.contains("mpegurl"))throw LocalFetchFailure(ClipError.UNAVAILABLE)
                        val length=connection.contentLengthLong
                        if(length>limit)throw LocalFetchFailure(ClipError.SIZE_LIMIT)
                        var total=0L
                        connection.inputStream.use{input->
                            val local=try{target.outputStream().buffered()}catch(_:IOException){throw LocalFetchFailure(ClipError.STORAGE)}
                            local.use{output->
                            val buffer=ByteArray(64*1024)
                            while(true){
                                if(Thread.currentThread().isInterrupted||active[id]!==connection)throw InterruptedException()
                                val size=input.read(buffer);if(size<0)break;if(size==0)continue
                                total+=size
                                if(total>limit)throw LocalFetchFailure(ClipError.SIZE_LIMIT)
                                try{output.write(buffer,0,size)}catch(_:IOException){throw LocalFetchFailure(ClipError.STORAGE)}
                                if(length>0)progress((total*100/length).coerceIn(0,100).toInt())
                            }
                        }}
                        if(total<=0||length>=0&&total!=length)throw LocalFetchFailure(ClipError.NETWORK)
                        return total
                    }
                }catch(e:IOException){
                    if(Thread.currentThread().isInterrupted||active[id]!==connection)throw InterruptedException()
                    throw LocalFetchFailure(ClipError.NETWORK)
                }finally{
                    active.remove(id,connection);connection.disconnect()
                }
            }
            throw LocalFetchFailure(ClipError.UNAVAILABLE)
        }catch(e:Exception){target.delete();throw e}
    }
}

/** Production always uses the fixed provider policy and system trust.
 * Test fixtures supply independent dependencies to BoundedMediaFetcher; no
 * debug endpoint, trust root or loopback exception is shipped here. */
internal object PlatformMediaBytes:LocalMediaBytes {
    private val fetcher=BoundedMediaFetcher(
        allowAddress=::directMediaAddress,
        publicDestination={uri->InetAddress.getAllByName(uri.host).let{addresses->addresses.isNotEmpty()&&addresses.all(::publicAddress)}},
        connectionFactory={uri->uri.toURL().openConnection() as HttpURLConnection}
    )
    override fun fetch(platform:ClipPlatform,address:URI,target:File,limit:Long,id:String,progress:(Int)->Unit):Long =
        fetcher.fetch(platform,address,target,limit,id,progress)
    fun stop(id:String)=fetcher.stop(id)
}

/** Operates only on controlled local cache files. The network boundary and
 * byte ceiling apply to both tracks combined. Never publish until actual
 * MediaExtractor confirms the expected real media tracks. */
internal class LocalMediaExecutor(
    private val bytes:LocalMediaBytes=PlatformMediaBytes,
    private val mux:(File,File,File,String)->Unit={video,audio,out,id->YoutubeDL.muxLocalMp4(video,audio,out,id)}
) {
    fun execute(plan:LocalMediaPlan,platform:ClipPlatform,id:String,dir:File,title:String?,update:(Int)->Unit):DownloadedClip?{
        if(plan is LocalMediaPlan.Delegate)return null
        if(plan is LocalMediaPlan.Unavailable)throw LocalFetchFailure(plan.reason)
        val output=File(dir,"video.mp4")
        val video=File(dir,"local-video.mp4")
        val audio=File(dir,"local-audio.m4a")
        try{
            when(plan){
                is LocalMediaPlan.Progressive->bytes.fetch(platform,plan.format.address,output,LOCAL_MEDIA_LIMIT,id){p->update(p.coerceIn(0,96))}
                is LocalMediaPlan.Separate->{
                    val first=bytes.fetch(platform,plan.video.address,video,LOCAL_MEDIA_LIMIT,id){p->update(p.coerceIn(0,100)*48/100)}
                    val remaining=LOCAL_MEDIA_LIMIT-first
                    if(remaining<=0)throw LocalFetchFailure(ClipError.SIZE_LIMIT)
                    bytes.fetch(platform,plan.audio.address,audio,remaining,id){p->update(48+p.coerceIn(0,100)*44/100)}
                    if(Thread.currentThread().isInterrupted)throw InterruptedException()
                    update(93)
                    mux(video,audio,output,id)
                }
                else->return null
            }
            if(output.length()>LOCAL_MEDIA_LIMIT)throw LocalFetchFailure(ClipError.SIZE_LIMIT)
            if(!output.isFile||output.length()<=0)throw NoPlayableVideo()
            val tracks=videoTracks(output)?:throw NoPlayableVideo()
            if(!tracks.audio||tracks.durationSeconds>600)throw NoPlayableVideo()
            update(97)
            return DownloadedClip(output,false,title,tracks)
        }catch(e:Exception){output.delete();throw e}
        finally{video.delete();audio.delete()}
    }
}
