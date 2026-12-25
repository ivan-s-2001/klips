package app.falseheat.clips

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Private durable queue. No source cookies, accounts, credentials or logs are stored. */
internal class ClipStore private constructor(context: Context) : SQLiteOpenHelper(context, "clips.db", null, 4) {
    private val _changes = MutableStateFlow(0L)
    val changes = _changes.asStateFlow()
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE clips (
            id TEXT PRIMARY KEY, url TEXT NOT NULL, platform TEXT NOT NULL, quality TEXT NOT NULL,
            state TEXT NOT NULL, progress INTEGER NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL,
            uri TEXT, error TEXT, file_name TEXT, silent INTEGER NOT NULL DEFAULT 0, title TEXT, duration_seconds INTEGER NOT NULL DEFAULT 0,
            width INTEGER NOT NULL DEFAULT 0, height INTEGER NOT NULL DEFAULT 0, share_pending INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("CREATE INDEX clips_state ON clips(state, created)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE clips ADD COLUMN silent INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE clips ADD COLUMN title TEXT")
            db.execSQL("ALTER TABLE clips ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE clips ADD COLUMN width INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE clips ADD COLUMN height INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) db.execSQL("ALTER TABLE clips ADD COLUMN share_pending INTEGER NOT NULL DEFAULT 0")
    }
    private fun changed() { _changes.value = _changes.value + 1 }

    private fun Cursor.record(): ClipRecord = ClipRecord(
        getString(0), ClipLink(getString(1), ClipPlatform.valueOf(getString(2))),
        Quality.valueOf(getString(3)), ClipState.valueOf(getString(4)), getInt(5),
        getLong(6), getLong(7), getString(8), getString(9)?.let(ClipError::valueOf), getString(10), getInt(11) != 0, getString(12), getInt(13), getInt(14), getInt(15), getInt(16) != 0
    )

    @Synchronized fun all(): List<ClipRecord> =
        readableDatabase.rawQuery("SELECT * FROM clips ORDER BY created DESC,id DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.record()) }
        }

    @Synchronized fun find(id: String): ClipRecord? =
        readableDatabase.rawQuery("SELECT * FROM clips WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) c.record() else null }

    /** Repeated taps or shares while the same clip is active reuse the existing request. */
    @Synchronized fun create(link: ClipLink, quality: Quality, sharePending: Boolean = false): String {
        check((parseSharedClip(link.url) as? LinkResult.Accepted)?.link == link)
        val current = readableDatabase.rawQuery(
            "SELECT id FROM clips WHERE url=? AND quality=? AND state IN ('QUEUED','ACTIVE','PUBLISHING') LIMIT 1",
            arrayOf(link.url, quality.name)
        ).use { if (it.moveToFirst()) it.getString(0) else null }
        if (current != null) {
            if (sharePending && find(current)?.sharePending != true)
                mutate(current, setOf(ClipState.QUEUED, ClipState.ACTIVE, ClipState.PUBLISHING), ContentValues().apply { put("share_pending", 1) })
            return current
        }
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        writableDatabase.insertOrThrow("clips", null, ContentValues().apply {
            put("id", id); put("url", link.url); put("platform", link.platform.name); put("quality", quality.name)
            put("state", ClipState.QUEUED.name); put("progress", -1); put("created", now); put("updated", now); put("share_pending", if (sharePending) 1 else 0)
        })
        changed()
        return id
    }

    private fun mutate(id: String, allowed: Set<ClipState>, values: ContentValues): Boolean {
        require(allowed.isNotEmpty())
        values.put("updated", System.currentTimeMillis())
        val where = "id=? AND state IN (" + allowed.joinToString(",") { "?" } + ")"
        val ok = writableDatabase.update("clips", values, where, (listOf(id) + allowed.map { it.name }).toTypedArray()) == 1
        if (ok) changed()
        return ok
    }

    @Synchronized fun activate(id: String): Boolean = mutate(id, setOf(ClipState.QUEUED, ClipState.ACTIVE), ContentValues().apply {
        put("state", ClipState.ACTIVE.name); put("progress", -1); putNull("error"); putNull("uri")
    })

    @Synchronized fun progress(id: String, percent: Int) {
        val existing = find(id) ?: return
        val next = percent.coerceIn(-1, 100)
        if (existing.state != ClipState.ACTIVE || existing.progress == next) return
        mutate(id, setOf(ClipState.ACTIVE), ContentValues().apply { put("progress", next) })
    }

    @Synchronized fun publishing(id: String, uri: String, name: String, silent: Boolean = false, title: String? = null, duration: Int = 0, width: Int = 0, height: Int = 0): Boolean = mutate(id, setOf(ClipState.ACTIVE), ContentValues().apply {
        put("state", ClipState.PUBLISHING.name); put("progress", 100); put("uri", uri); put("file_name", name); put("silent", if (silent) 1 else 0)
        put("title", title); put("duration_seconds", duration); put("width", width); put("height", height)
    })

    /** Serialize the final MediaStore visibility flip with user cancellation. If process death
     * occurs after visibility changed, the next worker reconciles the already-visible URI. */
    @Synchronized fun commit(id: String, uri: String, publish: () -> Unit): Boolean {
        val record = find(id) ?: return false
        if (record.state != ClipState.PUBLISHING || record.uri != uri) return false
        publish()
        return mutate(id, setOf(ClipState.PUBLISHING), ContentValues().apply {
            put("state", ClipState.DONE.name); put("progress", 100); putNull("error")
        })
    }

    @Synchronized fun queuedAgain(id: String): Boolean = mutate(id, setOf(ClipState.ACTIVE, ClipState.PUBLISHING), ContentValues().apply {
        put("state", ClipState.QUEUED.name); put("progress", -1); putNull("uri"); putNull("file_name"); put("silent", 0)
    })

    @Synchronized fun fail(id: String, error: ClipError): Boolean = mutate(id, setOf(ClipState.ACTIVE, ClipState.PUBLISHING, ClipState.QUEUED), ContentValues().apply {
        put("state", ClipState.FAILED.name); put("error", error.name); putNull("uri"); putNull("file_name"); put("silent", 0)
    })

    @Synchronized fun cancel(id: String): Boolean = mutate(id, setOf(ClipState.QUEUED, ClipState.ACTIVE, ClipState.PUBLISHING), ContentValues().apply {
        put("state", ClipState.CANCELED.name); putNull("error")
    })

    @Synchronized fun retry(id: String): Boolean = mutate(id, setOf(ClipState.FAILED, ClipState.CANCELED), ContentValues().apply {
        put("state", ClipState.QUEUED.name); put("progress", -1); putNull("error"); putNull("uri"); putNull("file_name"); put("silent", 0)
        put("share_pending", 1)
    })

    /** Claim automatic or notification-driven share exactly once across Activities.
     * Explicit user-selected gallery share remains available independently.
     */
    @Synchronized fun claimPendingShare(id: String): Boolean {
        val record = find(id) ?: return false
        if (record.state != ClipState.DONE || !record.sharePending) return false
        return mutate(id, setOf(ClipState.DONE), ContentValues().apply { put("share_pending", 0) })
    }

    /** Restore the notification/gallery action when the system chooser could not start. */
    @Synchronized fun restorePendingShare(id: String): Boolean {
        val record = find(id) ?: return false
        if (record.state != ClipState.DONE || record.sharePending) return false
        return mutate(id, setOf(ClipState.DONE), ContentValues().apply { put("share_pending", 1) })
    }

    @Synchronized fun markShareOpened(id: String): Boolean = mutate(id, setOf(ClipState.DONE), ContentValues().apply {
        put("share_pending", 0)
    })

    /** Remove history only. Never delete a published video from the user's gallery. */
    @Synchronized fun forget(id: String): Boolean {
        val record = find(id) ?: return false
        if (!record.state.terminal) return false
        val ok = writableDatabase.delete("clips", "id=?", arrayOf(id)) == 1
        if (ok) changed()
        return ok
    }

    companion object {
        @Volatile private var instance: ClipStore? = null
        fun get(context: Context): ClipStore = instance ?: synchronized(this) {
            instance ?: ClipStore(context.applicationContext).also { instance = it }
        }
    }
}
