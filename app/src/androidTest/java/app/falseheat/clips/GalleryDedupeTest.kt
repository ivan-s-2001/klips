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
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class GalleryDedupeTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val db=ClipStore.get(context)
    private fun link(url:String)=(parseSharedClip(url) as LinkResult.Accepted).link
    @Test fun activeAndCompletedDuplicatesReuseRealFileAndKeepAlbums(){
        val video=link("https://youtu.be/dedupe12345")
        val alternate=link("https://www.youtube.com/shorts/dedupe12345?si=fixture")
        val id=db.create(video,Quality.AUTO)
        val executor=Executors.newFixedThreadPool(4)
        val file=File.createTempFile("klips-dedupe-",".mp4",context.cacheDir)
        val album=requireNotNull(db.createAlbum("Проверка дублей"))
        val reservation=ClipGallery.reserve(context.contentResolver,"Klips-dedupe.mp4")
        var other:String?=null
        try {
            val duplicates=(0..7).map{executor.submit<String>{db.create(alternate,Quality.HD,true)}}.map{it.get()}
            assertTrue(duplicates.all{it==id})
            val created=requireNotNull(db.find(id)).created
            assertTrue(db.activate(id))
            InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use{input->file.outputStream().use{input.copyTo(it)}}
            assertTrue(db.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тест дубля",1,160,90))
            runBlocking{ClipGallery.copy(context.contentResolver,reservation.uri,file)}
            assertTrue(db.commit(id,reservation.uri.toString()){ClipGallery.publish(context.contentResolver,reservation.uri)})
            assertTrue(db.updateAlbumMembers(album,setOf(id),emptySet()))
            other=db.create(link("https://youtu.be/dedupe12346"),Quality.AUTO)
            assertEquals(other,db.all().first().id)
            assertEquals(id,db.create(alternate,Quality.FHD,true))
            val saved=requireNotNull(db.find(id));assertEquals(ClipState.DONE,saved.state)
            assertEquals(created,saved.created);assertEquals(reservation.uri.toString(),saved.uri)
            assertEquals(id,db.all().first().id);assertTrue(saved.sharePending)
            assertEquals(setOf(id),db.albumMemberships()[album])
            assertTrue(db.claimPendingShare(id));assertFalse(db.claimPendingShare(id))
            cleanupTestMedia(context.contentResolver,reservation.uri)
            assertEquals(id,db.create(alternate,Quality.HD))
            assertEquals(ClipState.QUEUED,db.find(id)?.state);assertNull(db.find(id)?.uri)
            assertEquals(setOf(id),db.albumMemberships()[album]);assertEquals(created,db.find(id)?.created)
        }finally{
            executor.shutdownNow();file.delete();db.deleteAlbum(album);cleanupTestMedia(context.contentResolver,reservation.uri)
            listOfNotNull(id,other).forEach{key->db.find(key)?.let{if(!it.state.terminal)db.cancel(key);db.forget(key)}}
        }
    }

    @Test fun firstPartyResolvedAliasCoalescesBeforeFilePublication(){
        val short=link("https://www.instagram.com/share/FixtureAlias23")
        val canonical=link("https://www.instagram.com/reel/FixtureMedia23/")
        val direct=db.create(canonical,Quality.AUTO)
        val alias=db.create(short,Quality.AUTO,true)
        try{
            assertNotEquals(direct,alias);assertTrue(db.activate(alias))
            assertEquals(direct,db.registerResolved(alias,canonical))
            assertEquals(direct,db.effective(alias)?.id);assertTrue(db.find(direct)?.sharePending==true)
            assertEquals(ClipState.CANCELED,db.find(alias)?.state);assertNull(db.find(alias)?.uri)
            assertEquals(direct,db.create(short,Quality.HD));assertEquals(direct,db.create(canonical,Quality.FHD))
            db.close();assertEquals(direct,db.effective(alias)?.id)
        }finally{listOf(alias,direct).forEach{key->db.find(key)?.let{if(!it.state.terminal)db.cancel(key);db.forget(key)}}}
    }
}
