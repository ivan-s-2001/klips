package app.falseheat.clips

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AlbumStoreTest {
    @Test fun membershipIsDurableIdempotentAndDeletingAlbumNeverDeletesMedia() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val store=ClipStore.get(ctx)
        saveConsent(ctx,false)
        val rows=mutableListOf<Pair<String,Uri>>()
        val albums=mutableListOf<String>()
        val file=File.createTempFile("klips-album-", ".mp4",ctx.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input -> file.outputStream().use{input.copyTo(it)} }
        try {
            for(i in 0..1) {
                val url=if(i==0)"https://youtu.be/albumxx000$i" else "https://www.instagram.com/share/AlbumFixture$i"
                val link=(parseSharedClip(url) as LinkResult.Accepted).link
                val id=store.create(link,Quality.AUTO)
                val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-album-$i.mp4")
                rows+=id to reservation.uri
                assertTrue(store.activate(id));assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"Тест $i",1,160,90))
                runBlocking{ClipGallery.copy(ctx.contentResolver,reservation.uri,file)}
                assertTrue(store.commit(id,reservation.uri.toString()){ClipGallery.publish(ctx.contentResolver,reservation.uri)})
            }
            val a=requireNotNull(store.createAlbum("  Семья  "));albums+=a
            val b=requireNotNull(store.createAlbum("Друзья"));albums+=b
            assertNull(store.createAlbum("семья"))
            assertNull(store.createAlbum("   "))
            assertFalse(store.renameAlbum(b,"Семья"))
            assertTrue(store.renameAlbum(b,"Отпуск"))
            val first=rows[0].first;val second=rows[1].first
            assertTrue(store.updateAlbumMembers(a,setOf(first,second),emptySet()))
            assertTrue(store.updateAlbumMembers(a,setOf(first),emptySet()))
            assertTrue(store.updateClipAlbums(first,setOf(b),emptySet()))
            assertEquals(setOf(first,second),store.albumMemberships()[a])
            assertEquals(setOf(first),store.albumMemberships()[b])
            store.close() // reopen actual SQLite handle to prove persistence
            assertTrue(store.albums().any{it.id==b&&it.name=="Отпуск"})
            assertEquals(setOf(first),store.albumMemberships()[b])
            assertTrue(store.deleteAlbum(a))
            assertNull(store.albumMemberships()[a])
            for((id,uri) in rows){assertNotNull(store.find(id));assertEquals(false,ClipGallery.pending(ctx.contentResolver,uri))}
            assertTrue(store.updateClipAlbums(second,setOf(b),emptySet()))
            assertTrue(store.updateAlbumMembers(b,emptySet(),setOf(second)))
            assertEquals(setOf(first),store.albumMemberships()[b])
            assertEquals(false,ClipGallery.pending(ctx.contentResolver,rows[1].second))
            assertTrue(runBlocking{ClipGallery.deleteSaved(ctx,first)})
            assertNull(store.find(first));assertTrue(store.albumMemberships()[b].orEmpty().isEmpty())
            assertNotNull(store.find(second))
        }finally{
            albums.forEach{store.deleteAlbum(it)}
            rows.forEach{(id,uri)->cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}
            file.delete()
        }
    }
}
