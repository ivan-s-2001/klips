package app.falseheat.clips
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueLocalRouteTest {
    @Test fun configuredLegacyEndpointCannotRouteNewOrRetriedWork()=runBlocking{
        assertTrue(BuildConfig.DEBUG)
        val context=ApplicationProvider.getApplicationContext<Context>()
        val store=ClipStore.get(context)
        val endpoint=requireNotNull(CobaltEndpoint.parse("https://owner.example.test/"))
        assertTrue(CobaltPrefs.save(context,endpoint,true))
        saveConsent(context,true)
        val seen=Channel<ClipRecord>(Channel.UNLIMITED)
        val ids=mutableListOf<String>()
        ClipWorker.syntheticDownload={_,record,_,_->seen.send(record);awaitCancellation()}
        try{
            val link=(parseSharedClip("https://youtu.be/localroute1") as LinkResult.Accepted).link
            val old=ClipQueue.add(context,link,Quality.HD);ids+=old
            val first=withTimeout(30_000){seen.receive()}
            assertEquals(old,first.id);assertNull(first.cobaltEndpoint)
            assertNull(store.find(old)?.cobaltEndpoint)
            assertEquals(endpoint,CobaltPrefs.selected(context))
            ClipQueue.cancel(context,old)
            ClipQueue.retry(context,old)
            val retried=withTimeout(30_000){seen.receive()};ids+=retried.id
            assertNotEquals(old,retried.id);assertNull(retried.cobaltEndpoint)
            assertEquals(retried.id,store.effective(old)?.id)
        }finally{
            ids.forEach{ClipQueue.cancel(context,it)}
            ClipWorker.syntheticDownload=null;seen.close();CobaltPrefs.disable(context);saveConsent(context,false)
            ids.forEach{key->store.find(key)?.let{if(!it.state.terminal)store.cancel(key);store.forget(key)}}
        }
    }
}
