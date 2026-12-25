package app.falseheat.clips
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class CobaltStoreTest {
    @Test fun endpointSnapshotIsExplicitDurableAndDuplicateKeepsActiveRoute(){
        val ctx=ApplicationProvider.getApplicationContext<Context>();val store=ClipStore.get(ctx)
        assertEquals(7,store.readableDatabase.version);CobaltPrefs.disable(ctx)
        val endpoint=requireNotNull(CobaltEndpoint.parse("https://owner.example.test/"))
        assertFalse(CobaltPrefs.save(ctx,endpoint,false));assertNull(CobaltPrefs.selected(ctx))
        val link=(parseSharedClip("https://youtu.be/cobalt00001") as LinkResult.Accepted).link
        val local=store.createRouted(link,Quality.AUTO,cobaltEndpoint=null)
        assertTrue(CobaltPrefs.save(ctx,endpoint,true))
        val remote=store.createRouted(link,Quality.AUTO,cobaltEndpoint=CobaltPrefs.selected(ctx)?.value)
        val ids=mutableListOf(local)
        try{
            assertEquals(local,remote);assertEquals(remote,store.createRouted(link,Quality.HD,cobaltEndpoint=endpoint.value))
            store.close();assertNull(store.find(local)?.cobaltEndpoint)
            assertTrue(store.cancel(remote))
            val fresh=requireNotNull(store.retryFresh(remote,endpoint.value));ids+=fresh;assertNotEquals(remote,fresh)
            store.close();assertEquals(endpoint.value,store.effective(remote)?.cobaltEndpoint)
            CobaltPrefs.disable(ctx);assertNull(CobaltPrefs.selected(ctx));assertEquals(endpoint.value,store.find(fresh)?.cobaltEndpoint)
            assertTrue(store.cancel(fresh))
            val next=requireNotNull(store.retryFresh(fresh,null));ids+=next;assertNotEquals(fresh,next)
            assertNull(store.effective(remote)?.cobaltEndpoint)
        }finally{CobaltPrefs.disable(ctx);ids.forEach{id->store.find(id)?.let{if(!it.state.terminal)store.cancel(id);store.forget(id)}}}
    }
}
