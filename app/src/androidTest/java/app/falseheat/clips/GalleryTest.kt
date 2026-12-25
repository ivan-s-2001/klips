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
        val fixtures = listOf(
            "Смотри https://www.youtube.com/shorts/abcdefghijk?si=test" to "https://www.youtube.com/watch?v=abcdefghijk",
            "https://www.instagram.com/share/ExampleToken9" to "https://www.instagram.com/share/ExampleToken9",
            "https://www.tiktok.com/t/ExampleToken9" to "https://www.tiktok.com/t/ExampleToken9/",
            "https://www.facebook.com/share/r/ExampleToken9" to "https://www.facebook.com/share/r/ExampleToken9/"
        )
        fixtures.forEach { (text, expected) ->
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").setClass(context, ShareActivity::class.java)
                .putExtra(Intent.EXTRA_TEXT, text)
            ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val result = parseSharedClip(activity.intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()) as LinkResult.Accepted
                    assertEquals(expected, result.link.url)
                    assertFalse(activity.isFinishing)
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { activity ->
                    assertFalse("Share target must not be a floating window", activity.window.isFloating)
                    assertFalse("No emulator freeform window", activity.isInMultiWindowMode)
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        val bounds = activity.windowManager.maximumWindowMetrics.bounds
                        val decor = activity.window.decorView
                        assertTrue("Share decor width should fill the device", decor.width >= bounds.width() * 0.9f)
                        assertTrue("Share decor height should fill the device", decor.height >= bounds.height() * 0.8f)
                    }
                }
                if (expected.contains("instagram")) captureCandidateScreenshot("share-target.png")
            }
        }
    }

    @Test fun shareBackReturnsToIndependentSourceApp() {
        assertFalse("The ordinary fallback suite must not grant notifications", downloadNotificationsAvailable(context))
        saveConsent(context, true) // consent exists but notifications are denied in background mode
        IncomingSharePrefs.set(context, IncomingShareMode.BACKGROUND)
        val action = "app.falseheat.clips.receiver.BACK.${UUID.randomUUID()}"
        val returned = CountDownLatch(1)
        val response = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == action) returned.countDown()
            }
        }
        ContextCompat.registerReceiver(context, response, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
        try {
            val caller = Intent().setComponent(ComponentName("app.falseheat.clips.receiver", "app.falseheat.clips.receiver.SendLinkActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("responseAction", action).putExtra("targetPackage", context.packageName)
                .putExtra("holdOnReturn", true)
            context.startActivity(caller)
            val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
            fun shell(command: String): String =
                android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }
            fun topAndTask(): String = shell("dumpsys activity activities").lineSequence().filter {
                it.contains("topResumedActivity") || it.contains("mResumedActivity") ||
                    it.contains("ShareActivity") || it.contains("SendLinkActivity") || it.contains("Task{")
            }.take(40).joinToString(" | ")
            fun focus(): String = shell("dumpsys window").lineSequence().filter {
                it.contains("mCurrentFocus") || it.contains("mFocusedApp")
            }.joinToString(" | ")
            val deadline = android.os.SystemClock.elapsedRealtime() + 15_000
            var foreground = false
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                val activities = shell("dumpsys activity activities")
                val resumed = activities.lineSequence().any {
                    (it.contains("topResumedActivity") || it.contains("mResumedActivity")) &&
                        it.contains(context.packageName) && it.contains("ShareActivity")
                }
                if (resumed && focus().contains("ShareActivity")) { foreground = true; break }
                android.os.SystemClock.sleep(150)
            }
            android.util.Log.e("KlipsSourceBackTest","BEFORE_BACK topTask=${topAndTask()} focus=${focus()}")
            assertTrue("Source must launch actual resumed focused Klips ShareActivity", foreground)
            // Physical Android BACK key, not accessibility global action on a potentially stale root.
            shell("input keyevent KEYCODE_BACK")
            val sourceReturned = returned.await(12, TimeUnit.SECONDS)
            android.util.Log.e("KlipsSourceBackTest","AFTER_BACK returned=$sourceReturned topTask=${topAndTask()} focus=${focus()}")
            assertTrue("Back returns to independent source Activity", sourceReturned)
            val focusDeadline=android.os.SystemClock.elapsedRealtime()+5_000
            var restored=false
            while(android.os.SystemClock.elapsedRealtime()<focusDeadline) {
                val after=shell("dumpsys activity activities").lineSequence().filter {
                    it.contains("topResumedActivity") || it.contains("mResumedActivity")
                }.joinToString(" ")
                if(after.contains("app.falseheat.clips.receiver") && after.contains("SendLinkActivity") &&
                    focus().contains("SendLinkActivity")) { restored=true;break }
                android.os.SystemClock.sleep(100)
            }
            android.util.Log.e("KlipsSourceBackTest","SOURCE_FOCUS_VERIFIED=$restored topTask=${topAndTask()} focus=${focus()}")
            assertTrue("Independent source must actually be resumed and focused",restored)
            // Close only our held synthetic source Activity after verification.
            shell("input keyevent KEYCODE_BACK")
        } finally {
            context.unregisterReceiver(response)
            saveConsent(context, false)
            IncomingSharePrefs.set(context, IncomingShareMode.IMMEDIATE)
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

    @Test fun independentReceiverReadsBothMultipleVideoUris() {
        saveConsent(context,false)
        val temp=fixture()
        val reservations=listOf(ClipGallery.reserve(resolver,"Klips-Batch-A-${UUID.randomUUID()}.mp4"),
            ClipGallery.reserve(resolver,"Klips-Batch-B-${UUID.randomUUID()}.mp4"))
        val action="app.falseheat.clips.receiver.RESULT.${UUID.randomUUID()}"
        val latch=CountDownLatch(1)
        val received=AtomicReference<Intent?>()
        val response=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){
            if(intent.action==action){received.set(intent);latch.countDown()}
        }}
        ContextCompat.registerReceiver(context,response,IntentFilter(action),ContextCompat.RECEIVER_EXPORTED)
        try{
            reservations.forEach{item->runBlocking{ClipGallery.copy(resolver,item.uri,temp)};ClipGallery.publish(resolver,item.uri)}
            val chooser=ClipGallery.shareMultipleIntent(resolver,reservations.map{it.uri})
            @Suppress("DEPRECATION")
            val payload=chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(Intent.ACTION_SEND_MULTIPLE,payload.action)
            assertEquals(2,payload.clipData?.itemCount)
            payload.component=ComponentName("app.falseheat.clips.receiver","app.falseheat.clips.receiver.ReceiveVideoActivity")
            payload.putExtra("responseAction",action).putExtra("responsePackage",context.packageName)
            ActivityScenario.launch(MainActivity::class.java).use{scenario->
                scenario.onActivity{it.startActivity(payload)}
                assertTrue(latch.await(15,TimeUnit.SECONDS))
                val actual=requireNotNull(received.get())
                assertNotEquals(android.os.Process.myUid(),actual.getIntExtra("receiverUid",-1))
                assertEquals(2,actual.getIntExtra("mediaCount",0))
                assertTrue(actual.getStringExtra("error"),actual.getBooleanExtra("granted",false))
                assertTrue(actual.getBooleanExtra("video",false));assertTrue(actual.getBooleanExtra("audio",false))
            }
        }finally{
            context.unregisterReceiver(response);reservations.forEach{cleanupTestMedia(resolver,it.uri)};temp.delete()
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
