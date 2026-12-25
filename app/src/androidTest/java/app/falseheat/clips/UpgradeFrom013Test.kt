package app.falseheat.clips

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val OLD_CODE=4L
private const val NEW_CODE=7L
private const val MARKER="klips-013-to-016"
private fun upgradeContext():Context=ApplicationProvider.getApplicationContext<Context>().also {
    assertEquals("app.falseheat.clips.x86audit",it.packageName) // never touch stable/user app
}
private fun code(context:Context)=context.packageManager.getPackageInfo(context.packageName,0).longVersionCode

/** Run on exact old 0.1.3 x86 debug compatibility build (same prod source, test signer).
 * Calls only methods present in old app, no new album code. */
@RunWith(AndroidJUnit4::class)
class UpgradeFrom013SeedTest {
    @Test fun seedVersion4MediaAndPreferences() {
        val ctx=upgradeContext()
        assertEquals(OLD_CODE,code(ctx))
        val store=ClipStore.get(ctx)
        assertEquals(4,store.readableDatabase.version)
        assertTrue(store.all().isEmpty())
        val prefs=ctx.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        val edit=prefs.edit().putString("upgrade_marker",MARKER).putString("theme","DARK")
            .putString("video_sort","OLDEST").putString("download_quality","HD").putBoolean("rights",false)
        val file=File.createTempFile("klips-upgrade013-", ".mp4",ctx.cacheDir)
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input -> file.outputStream().use{input.copyTo(it)} }
            assertTrue(hasVideoAndAudio(file))
            for(i in 0..1) {
                val url=if(i==0)"https://youtu.be/upgradx000$i" else "https://www.instagram.com/share/UpgradeFixture$i"
                val link=(parseSharedClip(url) as LinkResult.Accepted).link
                val id=store.create(link,Quality.HD,sharePending=i==0)
                val reservation=ClipGallery.reserve(ctx.contentResolver,"Klips-Upgrade013-$i.mp4")
                assertTrue(store.activate(id));assertTrue(store.publishing(id,reservation.uri.toString(),reservation.displayName,false,"История $i",1,160,90))
                runBlocking{ClipGallery.copy(ctx.contentResolver,reservation.uri,file)}
                assertTrue(store.commit(id,reservation.uri.toString()){ClipGallery.publish(ctx.contentResolver,reservation.uri)})
                val row=requireNotNull(store.find(id))
                edit.putString("upgrade_id_$i",id).putString("upgrade_uri_$i",reservation.uri.toString()).putLong("upgrade_created_$i",row.created)
            }
            assertTrue(edit.commit())
        }finally{file.delete()}
    }
}

/** Run only AFTER adb install -r same ephemeral signer, no clear/uninstall.
 * Actual SQLite migration 4->5 including original media URI/audio+video and preferences. */
@RunWith(AndroidJUnit4::class)
class UpgradeFrom013VerifyTest {
    @Test fun verifyVersion7AlbumMigrationAndExistingMedia() {
        val ctx=upgradeContext()
        assertEquals(NEW_CODE,code(ctx))
        val prefs=ctx.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        assertEquals(MARKER,prefs.getString("upgrade_marker",null))
        assertEquals("DARK",prefs.getString("theme",null))
        assertEquals("OLDEST",prefs.getString("video_sort",null))
        assertEquals("HD",prefs.getString("download_quality",null))
        assertFalse(prefs.getBoolean("rights",true))
        val store=ClipStore.get(ctx)
        assertEquals(5,store.readableDatabase.version)
        assertTrue(store.albums().isEmpty())
        assertTrue(store.albumMemberships().isEmpty())
        val ids=(0..1).map{i->requireNotNull(prefs.getString("upgrade_id_$i",null))}
        val uris=(0..1).map{i->Uri.parse(requireNotNull(prefs.getString("upgrade_uri_$i",null)))}
        var album:String?=null
        try{
            for(i in 0..1){
                val row=requireNotNull(store.find(ids[i]))
                assertEquals(ClipState.DONE,row.state)
                assertEquals("История $i",row.title)
                assertEquals(Quality.HD,row.quality)
                assertEquals(prefs.getLong("upgrade_created_$i",-1L),row.created)
                assertEquals(i==0,row.sharePending)
                assertEquals(uris[i].toString(),row.uri)
                assertEquals(false,ClipGallery.pending(ctx.contentResolver,uris[i]))
                val extractor=MediaExtractor()
                try{
                    extractor.setDataSource(ctx,uris[i],null)
                    val mime=(0 until extractor.trackCount).map{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)}
                    assertTrue(mime.any{it?.startsWith("video/")==true})
                    assertTrue(mime.any{it?.startsWith("audio/")==true})
                }finally{extractor.release()}
            }
            val created=requireNotNull(store.createAlbum("После обновления"))
            album=created
            assertTrue(store.updateAlbumMembers(created,ids.toSet(),emptySet()))
            store.close()
            assertEquals(ids.toSet(),store.albumMemberships()[created])
            assertTrue(store.deleteAlbum(created))
            ids.forEach{assertNotNull(store.find(it))}
            uris.forEach{assertEquals(false,ClipGallery.pending(ctx.contentResolver,it))}
        }finally{
            album?.let{store.deleteAlbum(it)}
            ids.zip(uris).forEach{(id,uri)->cleanupTestMedia(ctx.contentResolver,uri);store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}
        }
    }
}
