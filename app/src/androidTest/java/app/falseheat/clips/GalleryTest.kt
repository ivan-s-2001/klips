package app.falseheat.clips

import android.content.ContentResolver
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class GalleryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver: ContentResolver = context.contentResolver

    private fun fixture(): File =
        File.createTempFile("klips-test-", ".mp4", context.cacheDir).also { file ->
            InstrumentationRegistry.getInstrumentation().context.assets.open("test-tone.mp4").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        }

    @Test fun uniqueNamesPendingCancelAndGalleryIndex() = runBlocking {
        val temp = fixture()
        assertTrue(hasVideoAndAudio(temp))
        val name = "Klips-instrumentation-${UUID.randomUUID()}.mp4"
        val firstReservation = ClipGallery.reserve(resolver, name)
        val secondReservation = ClipGallery.reserve(resolver, name)
        val first = firstReservation.uri
        val second = secondReservation.uri
        try {
            assertNotEquals(first, second)
            assertNotEquals(firstReservation.displayName, secondReservation.displayName)
            assertEquals(true, ClipGallery.pending(resolver, first))
            assertEquals(true, ClipGallery.pending(resolver, second))
            ClipGallery.copy(resolver, first, temp)
            ClipGallery.publish(resolver, first)
            assertEquals(false, ClipGallery.pending(resolver, first))
            val visibleName = resolver.query(first, arrayOf(MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals(temp.length(), it.getLong(1))
                it.getString(0)
            }
            assertTrue(visibleName.endsWith(".mp4"))
            assertEquals(firstReservation.displayName, visibleName)
            // A cancellation after final publication must not erase the user's video.
            ClipGallery.deletePending(resolver, first)
            assertEquals(false, ClipGallery.pending(resolver, first))
            // A duplicate reservation remains independently cancelable.
            ClipGallery.copy(resolver, second, temp)
            ClipGallery.deletePending(resolver, second)
            assertNull(ClipGallery.pending(resolver, second))
            assertEquals(Intent.ACTION_VIEW, ClipGallery.viewIntent(first).action)
            assertEquals(first, ClipGallery.viewIntent(first).data)
            assertTrue(ClipGallery.viewIntent(first).flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val chooser = ClipGallery.shareIntent(resolver, first)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            @Suppress("DEPRECATION")
            val payload = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(Intent.ACTION_SEND, payload.action)
            assertEquals("video/mp4", payload.type)
            assertEquals(first, payload.clipData!!.getItemAt(0).uri)
            assertTrue(payload.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(first, chooser.clipData!!.getItemAt(0).uri)
        } finally {
            // Only the two fixtures created by this test are deleted.
            cleanupTestMedia(resolver, first); cleanupTestMedia(resolver, second); temp.delete()
        }
    }

    @Test fun androidShareTargetLaunchesWithTextOnly() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").setClass(context, ShareActivity::class.java)
            .putExtra(Intent.EXTRA_TEXT, "Смотри https://www.youtube.com/shorts/abcdefghijk?si=test")
        ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val result = parseSharedClip(activity.intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()) as LinkResult.Accepted
                assertEquals("https://www.youtube.com/watch?v=abcdefghijk", result.link.url)
                assertFalse(activity.isFinishing)
            }
            captureCandidateScreenshot("share-target.png")
        }
    }

    @Test fun independentReceiverReadsBothRealMediaTracksUsingGrantedUri() {
        saveConsent(context, false)
        val temp = fixture()
        val reservation = ClipGallery.reserve(resolver, "Klips-Receiver-${UUID.randomUUID()}.mp4")
        val responseAction = "app.falseheat.clips.receiver.RESULT.${UUID.randomUUID()}"
        val latch = CountDownLatch(1)
        val received = AtomicReference<Intent?>()
        val response = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == responseAction) { received.set(intent); latch.countDown() }
            }
        }
        ContextCompat.registerReceiver(context, response, IntentFilter(responseAction), ContextCompat.RECEIVER_EXPORTED)
        try {
            runBlocking { ClipGallery.copy(resolver, reservation.uri, temp) }
            ClipGallery.publish(resolver, reservation.uri)
            val chooser = ClipGallery.shareIntent(resolver, reservation.uri)
            @Suppress("DEPRECATION")
            val payload = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            // Deliver the exact chooser payload and grant to an independently installed app.
            // No app UID or storage permission is shared with the receiver.
            payload.component = ComponentName("app.falseheat.clips.receiver", "app.falseheat.clips.receiver.ReceiveVideoActivity")
            payload.putExtra("responseAction", responseAction).putExtra("responsePackage", context.packageName)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.startActivity(payload) }
                assertTrue("Independent receiver did not consume the actual URI", latch.await(15, TimeUnit.SECONDS))
                val result = requireNotNull(received.get())
                assertNotEquals(android.os.Process.myUid(), result.getIntExtra("receiverUid", -1))
                assertTrue(result.getStringExtra("error"), result.getBooleanExtra("granted", false))
                assertTrue("Receiver did not read video", result.getBooleanExtra("video", false))
                assertTrue("Receiver did not read audio", result.getBooleanExtra("audio", false))
            }
        } finally {
            context.unregisterReceiver(response)
            cleanupTestMedia(resolver, reservation.uri)
            temp.delete()
        }
    }

    @Test fun onlyExplicitSourceSilenceAllowsVideoWithoutAudio() {
        assertTrue(sourceExplicitlySilent(org.json.JSONObject("""{"formats":[{"vcodec":"avc1","acodec":"none"}]}""")))
        assertFalse(sourceExplicitlySilent(org.json.JSONObject("""{"formats":[{"vcodec":"avc1","acodec":"none"},{"vcodec":"none","acodec":"aac"}]}""")))
        assertFalse(sourceExplicitlySilent(org.json.JSONObject("""{"formats":[{"vcodec":"avc1"}]}""")))
    }

    @Test fun queueStateAndLateCancelAreAtomic() {
        val store = ClipStore.get(context)
        val link = (parseSharedClip("https://youtu.be/abcdefghijk") as LinkResult.Accepted).link
        val id = store.create(link, Quality.FHD)
        val same = store.create(link, Quality.FHD)
        assertEquals(id, same)
        assertTrue(store.activate(id))
        assertTrue(store.publishing(id, "content://test/fixture", "fixture.mp4"))
        var published = false
        assertTrue(store.cancel(id))
        assertFalse(store.commit(id, "content://test/fixture") { published = true })
        assertFalse(published)
        assertEquals(ClipState.CANCELED, store.find(id)?.state)
        assertTrue(store.forget(id))
    }
}

/** Android returns SecurityException for a second deletion of an already removed row.
 * Only clean up a still-existing fixture; never hide an assertion or repeat the app's deletion.
 */
internal fun cleanupTestMedia(resolver: ContentResolver, uri: android.net.Uri) {
    when (ClipGallery.pending(resolver, uri)) {
        true -> ClipGallery.deletePending(resolver, uri)
        false -> resolver.delete(uri, null, null)
        null -> Unit
    }
}
