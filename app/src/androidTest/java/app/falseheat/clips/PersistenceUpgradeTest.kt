package app.falseheat.clips

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

private const val UPGRADE_ID = "70b20002-5000-4000-8000-012345678901"
private const val MARKER = "stable-upgrade-fixture"
private const val TITLE = "Сохранённый тестовый ролик"
private fun stableContext(): Context = ApplicationProvider.getApplicationContext<Context>().also {
    // Default debug CI should never run the stable package's destructive fixture setup.
    assumeTrue(it.packageName == "app.falseheat.clips")
}
private fun versionCode(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

/**
 * Runs against the pinned older, v3 schema APK. This class uses Android framework only;
 * it deliberately does not reference methods introduced in the new target APK.
 */
@RunWith(AndroidJUnit4::class)
class PersistenceSeedTest {
    @Test fun seedVersion100() {
        val ctx = stableContext()
        assertEquals(100L, versionCode(ctx))
        val resolver = ctx.contentResolver
        val name = "Klips-Upgrade-${UUID.randomUUID()}.mp4"
        val uri = requireNotNull(resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Клипс")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }))
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        requireNotNull(resolver.openOutputStream(uri, "w")).use { out -> assets.open("test-tone.mp4").use { it.copyTo(out) } }
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        val published = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            resolver.update(uri, values, Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) })
        else resolver.update(uri, values, null, null)
        assertEquals(1, published)
        ctx.openOrCreateDatabase("clips.db", Context.MODE_PRIVATE, null).use { db ->
            assertTrue(db.version == 0 || db.version == 3)
            db.execSQL("""CREATE TABLE IF NOT EXISTS clips (
                id TEXT PRIMARY KEY, url TEXT NOT NULL, platform TEXT NOT NULL, quality TEXT NOT NULL,
                state TEXT NOT NULL, progress INTEGER NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL,
                uri TEXT, error TEXT, file_name TEXT, silent INTEGER NOT NULL DEFAULT 0, title TEXT,
                duration_seconds INTEGER NOT NULL DEFAULT 0, width INTEGER NOT NULL DEFAULT 0, height INTEGER NOT NULL DEFAULT 0)""")
            db.execSQL("CREATE INDEX IF NOT EXISTS clips_state ON clips(state, created)")
            db.version = 3
            db.insertOrThrow("clips", null, ContentValues().apply {
                put("id", UPGRADE_ID); put("url", "https://www.youtube.com/watch?v=abcdefghijk")
                put("platform", "YOUTUBE"); put("quality", "AUTO"); put("state", "DONE")
                put("progress", 100); put("created", 123456789L); put("updated", 123456790L)
                put("uri", uri.toString()); put("file_name", name); put("silent", 0); put("title", TITLE)
                put("duration_seconds", 1); put("width", 160); put("height", 90)
            })
        }
        assertTrue(ctx.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit()
            .putString("theme", "DARK").putString("video_sort", "TITLE").putBoolean("rights", false)
            .putString("upgrade_marker", MARKER).commit())
    }
}

/** Runs after adb install -r of versionCode 101 with the same ephemeral signing identity. */
@RunWith(AndroidJUnit4::class)
class PersistenceVerifyTest {
    @Test fun verifyVersion101() {
        val ctx = stableContext()
        assertEquals(101L, versionCode(ctx))
        val preferences = ctx.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        assertEquals("DARK", preferences.getString("theme", null))
        assertEquals("TITLE", preferences.getString("video_sort", null))
        assertEquals(MARKER, preferences.getString("upgrade_marker", null))
        assertFalse(preferences.getBoolean("rights", true))
        val store = ClipStore.get(ctx)
        val row = requireNotNull(store.find(UPGRADE_ID))
        assertEquals(ClipState.DONE, row.state)
        assertEquals(TITLE, row.title)
        assertEquals(1, row.durationSeconds)
        assertEquals(160, row.width)
        assertEquals(90, row.height)
        assertEquals(123456789L, row.created)
        assertFalse(row.sharePending)
        assertEquals(6, store.readableDatabase.version)
        assertNull(row.cobaltEndpoint)
        val uri = Uri.parse(requireNotNull(row.uri))
        assertEquals(false, ClipGallery.pending(ctx.contentResolver, uri))
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(ctx, uri, null)
            val mime = (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
            assertTrue(mime.any { it?.startsWith("video/") == true })
            assertTrue(mime.any { it?.startsWith("audio/") == true })
        } finally { extractor.release() }
        // Only this test fixture is removed; the device is disposable.
        assertEquals(1, ctx.contentResolver.delete(uri, null, null))
        assertTrue(store.forget(UPGRADE_ID))
    }
}
