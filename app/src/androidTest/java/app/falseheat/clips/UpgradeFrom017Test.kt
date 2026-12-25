package app.falseheat.clips
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
private const val MARK="klips-017-to-018"
private fun migrationContext():Context=ApplicationProvider.getApplicationContext<Context>().also{assertEquals("app.falseheat.clips.x86audit",it.packageName)}
private fun version(c:Context)=c.packageManager.getPackageInfo(c.packageName,0).longVersionCode

@RunWith(AndroidJUnit4::class)
class UpgradeFrom017SeedTest{
    @Test fun seedVersion8VideoAlbumAndPreferences(){
        val ctx=migrationContext();assertEquals(8L,version(ctx))
        val store=ClipStore.get(ctx);assertEquals(6,store.readableDatabase.version);assertTrue(store.all().isEmpty())
        val f=File.createTempFile("klips-017-upgrade-",".mp4",ctx.cacheDir)
        try{
            InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use{input->f.outputStream().use{input.copyTo(it)}}
            val link=(parseSharedClip("https://youtu.be/up017000001") as LinkResult.Accepted).link
            val id=store.create(link,Quality.HD,sharePending=true)
            val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-017-upgrade.mp4")
            assertTrue(store.activate(id));assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Видео из 0.1.7",1,160,90))
            runBlocking{ClipGallery.copy(ctx.contentResolver,reservation.uri,f)}
            assertTrue(store.commit(id,reservation.uri.toString()){ClipGallery.publish(ctx.contentResolver,reservation.uri)})
            val album=requireNotNull(store.createAlbum("Старый альбом"));assertTrue(store.updateAlbumMembers(album,setOf(id),emptySet()))
            val endpoint=requireNotNull(CobaltEndpoint.parse("https://owner.example.test/"))
            assertTrue(CobaltPrefs.save(ctx,endpoint,true))
            val pending=store.createRouted((parseSharedClip("https://youtu.be/up017000002") as LinkResult.Accepted).link,Quality.HD,false,endpoint.value)
            assertEquals(endpoint.value,store.find(pending)?.cobaltEndpoint)
            assertTrue(ctx.getSharedPreferences("preferences",Context.MODE_PRIVATE).edit().putString("upgrade_marker",MARK)
                .putString("upgrade_pending",pending)
                .putString("upgrade_id",id).putString("upgrade_album",album).putString("upgrade_uri",reservation.uri.toString())
                .putString("theme","DARK").putString("video_sort","OLDEST").putBoolean("rights",false).commit())
        }finally{f.delete()}
    }
}
@RunWith(AndroidJUnit4::class)
class UpgradeFrom017VerifyTest{
    @Test fun verifyVersion9RetainsMediaAlbumAndDoesNotForceWelcome(){
        val ctx=migrationContext();assertEquals(9L,version(ctx));val p=ctx.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        assertEquals(MARK,p.getString("upgrade_marker",null));assertEquals("DARK",p.getString("theme",null))
        assertEquals("OLDEST",p.getString("video_sort",null));assertFalse(p.getBoolean("rights",true))
        val store=ClipStore.get(ctx);assertEquals(8,store.readableDatabase.version)
        val id=requireNotNull(p.getString("upgrade_id",null));val album=requireNotNull(p.getString("upgrade_album",null))
        val uri=Uri.parse(requireNotNull(p.getString("upgrade_uri",null)))
        val pending=requireNotNull(p.getString("upgrade_pending",null))
        try{
            val row=requireNotNull(store.find(id))
            assertEquals(row.created,row.activityAt);assertEquals(mediaIdentity(row.link),row.mediaKey);assertEquals(ClipState.DONE,row.state);assertEquals("Видео из 0.1.7",row.title)
            assertEquals(uri.toString(),row.uri);assertTrue(row.sharePending)
            assertNull(row.cobaltEndpoint);assertNull(CobaltPrefs.selected(ctx))
            assertEquals("https://owner.example.test/",CobaltPrefs.configured(ctx)?.value)
            assertEquals(ClipState.QUEUED,store.find(pending)?.state);assertNull(store.find(pending)?.cobaltEndpoint)
            assertEquals(setOf(id),store.albumMemberships()[album]);assertEquals("Старый альбом",store.albums().single{it.id==album}.name)
            assertEquals(false,ClipGallery.pending(ctx.contentResolver,uri))
            val ex=android.media.MediaExtractor()
            try{ex.setDataSource(ctx,uri,null);val mime=(0 until ex.trackCount).map{ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)}
                assertTrue(mime.any{it?.startsWith("video/")==true});assertTrue(mime.any{it?.startsWith("audio/")==true})
            }finally{ex.release()}
            assertFalse(WelcomePrefs.shouldShow(ctx))
            // Old pending URL resumes through the actual queue with local route.
            saveConsent(ctx,true)
            val observed=CompletableDeferred<ClipRecord>()
            ClipWorker.syntheticDownload={_,record,_,_->observed.complete(record);awaitCancellation()}
            runBlocking {
                try {
                    ClipQueue.recover(ctx)
                    val local=withTimeout(20_000){observed.await()}
                    assertEquals(pending,local.id);assertNull(local.cobaltEndpoint)
                } finally { ClipQueue.cancel(ctx,pending);ClipWorker.syntheticDownload=null;saveConsent(ctx,false) }
            }
        }finally{store.find(pending)?.let{if(!it.state.terminal)store.cancel(pending);store.forget(pending)};store.deleteAlbum(album);cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}
    }
}
