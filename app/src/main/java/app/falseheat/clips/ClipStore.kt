package app.falseheat.clips

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Private durable queue. No source cookies, accounts, credentials or logs are stored. */
internal class ClipStore private constructor(context: Context) : SQLiteOpenHelper(context, "clips.db", null, 8) {
    private val appContext = context.applicationContext
    private val resolver = context.contentResolver
    private val _changes = MutableStateFlow(0L)
    val changes = _changes.asStateFlow()
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }
    private fun createAlbumTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS albums(
            id TEXT PRIMARY KEY, name TEXT NOT NULL, name_key TEXT NOT NULL UNIQUE, created INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS album_members(
            album_id TEXT NOT NULL REFERENCES albums(id) ON DELETE CASCADE,
            clip_id TEXT NOT NULL REFERENCES clips(id) ON DELETE CASCADE,
            PRIMARY KEY(album_id,clip_id))""")
        db.execSQL("CREATE INDEX IF NOT EXISTS album_members_clip ON album_members(clip_id)")
    }
    private fun createAliasTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS clip_aliases(media_key TEXT PRIMARY KEY, clip_id TEXT NOT NULL REFERENCES clips(id) ON DELETE CASCADE)")
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE clips (
            id TEXT PRIMARY KEY, url TEXT NOT NULL, platform TEXT NOT NULL, quality TEXT NOT NULL,
            state TEXT NOT NULL, progress INTEGER NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL,
            uri TEXT, error TEXT, file_name TEXT, silent INTEGER NOT NULL DEFAULT 0, title TEXT, duration_seconds INTEGER NOT NULL DEFAULT 0,
            width INTEGER NOT NULL DEFAULT 0, height INTEGER NOT NULL DEFAULT 0, share_pending INTEGER NOT NULL DEFAULT 0,
            cobalt_endpoint TEXT NOT NULL DEFAULT '', activity_at INTEGER NOT NULL DEFAULT 0,
            media_key TEXT, redirect_to TEXT)""")
        db.execSQL("CREATE INDEX clips_state ON clips(state, created)")
        createAlbumTables(db)
        createAliasTable(db)
        db.execSQL("CREATE INDEX clips_identity ON clips(media_key,state,activity_at)")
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
        if (oldVersion < 5) createAlbumTables(db)
        if (oldVersion < 6) db.execSQL("ALTER TABLE clips ADD COLUMN cobalt_endpoint TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE clips ADD COLUMN activity_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE clips ADD COLUMN media_key TEXT")
            db.execSQL("ALTER TABLE clips ADD COLUMN redirect_to TEXT")
            db.execSQL("UPDATE clips SET activity_at=created")
            val keys = db.rawQuery("SELECT id,url,platform FROM clips", null).use { c ->
                buildList { while (c.moveToNext()) {
                    val key = mediaIdentity(ClipLink(c.getString(1), ClipPlatform.valueOf(c.getString(2))))
                    if (key != null) add(c.getString(0) to key)
                } }
            }
            keys.forEach { (id,key) -> db.update("clips", ContentValues().apply { put("media_key",key) }, "id=?", arrayOf(id)) }
            createAliasTable(db)
            db.execSQL("CREATE INDEX clips_identity ON clips(media_key,state,activity_at)")
        }
        if(oldVersion<8) {
            // Old pending server requests are now local-only. Preserve saved rows,
            // file URIs, memberships and private endpoint configuration/history.
            db.execSQL("UPDATE clips SET cobalt_endpoint='' WHERE state IN ('QUEUED','ACTIVE','PUBLISHING')")
            CobaltPrefs.disable(appContext)
        }
    }
    private fun changed() { _changes.value = _changes.value + 1 }

    private fun Cursor.record(): ClipRecord = ClipRecord(
        getString(0), ClipLink(getString(1), ClipPlatform.valueOf(getString(2))),
        Quality.valueOf(getString(3)), ClipState.valueOf(getString(4)), getInt(5),
        getLong(6), getLong(7), getString(8), getString(9)?.let(ClipError::valueOf), getString(10), getInt(11) != 0, getString(12), getInt(13), getInt(14), getInt(15), getInt(16) != 0, getString(17).takeIf { it.isNotBlank() }, getLong(18).takeIf { it > 0 } ?: getLong(6), getString(19), getString(20)
    )

    @Synchronized fun all(): List<ClipRecord> =
        readableDatabase.rawQuery("SELECT * FROM clips ORDER BY activity_at DESC,id DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.record()) }
        }

    @Synchronized fun find(id: String): ClipRecord? =
        readableDatabase.rawQuery("SELECT * FROM clips WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) c.record() else null }

    /** Repeated taps or shares while the same clip is active reuse the existing request. */
    @Synchronized fun create(link: ClipLink, quality: Quality, sharePending: Boolean = false): String =
        createRouted(link,quality,sharePending,null)

    @Synchronized fun createRouted(link: ClipLink, quality: Quality, sharePending: Boolean = false, cobaltEndpoint: String?): String {
        check((parseSharedClip(link.url) as? LinkResult.Accepted)?.link == link)
        require(cobaltEndpoint==null||CobaltEndpoint.parse(cobaltEndpoint)?.value==cobaltEndpoint)
        val key = requireNotNull(mediaIdentity(link))
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            val activity = maxOf(now,db.rawQuery("SELECT COALESCE(MAX(activity_at),0) FROM clips",null).use{it.moveToFirst();it.getLong(0)}+1)
            val matches = db.rawQuery(
                "SELECT * FROM clips WHERE (media_key=? OR id=(SELECT clip_id FROM clip_aliases WHERE media_key=?)) AND redirect_to IS NULL ORDER BY activity_at DESC,id DESC",
                arrayOf(key,key)
            ).use { c -> buildList { while(c.moveToNext()) add(c.record()) } }
            // Existing visible and readable video wins, regardless of requested format or route.
            val done = matches.firstOrNull { it.state == ClipState.DONE && savedFileExists(it) }
            val busy = matches.firstOrNull { !it.state.terminal }
            val existing = done ?: busy ?: matches.firstOrNull()
            // A terminal worker can still be unwinding or waiting for WorkManager's
            // cancel transaction. Never reuse that worker ID for a fresh download.
            // Reusing a real published file, or coalescing active work, does not create one.
            val restarting = existing != null && done == null && busy == null
            val id = if (restarting || existing == null) UUID.randomUUID().toString() else existing.id
            if (existing == null || restarting) {
                val canonicalKey = existing?.mediaKey ?: key
                db.insertOrThrow("clips", null, ContentValues().apply {
                    put("id", id); put("url", link.url); put("platform", link.platform.name); put("quality", quality.name)
                    put("state", ClipState.QUEUED.name); put("progress", -1)
                    put("created", existing?.created ?: now); put("updated", now)
                    put("activity_at",activity); put("media_key",canonicalKey)
                    put("share_pending", if (sharePending || existing?.sharePending == true) 1 else 0)
                    put("cobalt_endpoint",cobaltEndpoint.orEmpty())
                    // Preserve known descriptive metadata, not inaccessible file bytes.
                    existing?.let { prior ->
                        put("title",prior.title);put("duration_seconds",prior.durationSeconds)
                        put("width",prior.width);put("height",prior.height)
                    }
                })
                if(restarting && existing != null) {
                    // Same logical library record: transfer memberships, preserve prior
                    // date/title, and route UI holding the previous request ID to this one.
                    transferLogicalRecord(db,existing.id,id)
                    if(canonicalKey!=key)db.insertWithOnConflict("clip_aliases",null,ContentValues().apply{
                        put("media_key",key);put("clip_id",id)
                    },SQLiteDatabase.CONFLICT_REPLACE)
                }
            } else {
                val values = ContentValues().apply {
                    put("activity_at", activity); put("updated", now)
                    if (sharePending) put("share_pending",1)
                }
                check(db.update("clips", values, "id=?", arrayOf(id)) == 1)
            }
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
            changed()
        }
    }

    private fun transferLogicalRecord(db:SQLiteDatabase,oldId:String,newId:String) {
        require(oldId!=newId)
        db.execSQL("INSERT OR IGNORE INTO album_members(album_id,clip_id) SELECT album_id,? FROM album_members WHERE clip_id=?",
            arrayOf<Any>(newId,oldId))
        db.delete("album_members","clip_id=?",arrayOf(oldId))
        db.update("clip_aliases",ContentValues().apply{put("clip_id",newId)},"clip_id=?",arrayOf(oldId))
        db.update("clips",ContentValues().apply{put("redirect_to",newId)},"redirect_to=?",arrayOf(oldId))
        check(db.update("clips",ContentValues().apply{put("redirect_to",newId);put("share_pending",0)},"id=?",arrayOf(oldId))==1)
    }

    /** Record a verified same-platform first-party redirect before any media download.
     * Workers are serialized, and the same store lock protects request creation. */
    @Synchronized fun registerResolved(id: String, resolved: ClipLink): String? {
        check((parseSharedClip(resolved.url) as? LinkResult.Accepted)?.link == resolved)
        val current = find(id) ?: return null
        if (current.state != ClipState.ACTIVE || current.link.platform != resolved.platform) return null
        val key = requireNotNull(mediaIdentity(resolved))
        val db = writableDatabase
        db.beginTransaction()
        try {
            val others = db.rawQuery(
                "SELECT * FROM clips WHERE media_key=? AND id<>? AND redirect_to IS NULL ORDER BY activity_at DESC,id DESC",
                arrayOf(key,id)
            ).use { c -> buildList { while(c.moveToNext()) add(c.record()) } }
            val target = others.firstOrNull { it.state == ClipState.DONE && savedFileExists(it) }
                ?: others.firstOrNull { !it.state.terminal }
            val selected = target?.id ?: id
            current.mediaKey?.let { former ->
                if (former != key) db.insertWithOnConflict("clip_aliases",null,ContentValues().apply {
                    put("media_key",former); put("clip_id",selected)
                },SQLiteDatabase.CONFLICT_REPLACE)
            }
            if (target == null) {
                // A missing formerly saved file, or failed/canceled canonical
                // request, must not leave a second visible history tile/albums.
                val stale=others.firstOrNull()
                check(db.update("clips",ContentValues().apply {
                    put("media_key",key);put("url",resolved.url)
                    stale?.let{prior->
                        put("created",prior.created)
                        if(prior.title!=null)put("title",prior.title)
                        put("duration_seconds",prior.durationSeconds);put("width",prior.width);put("height",prior.height)
                    }
                },"id=?",arrayOf(id))==1)
                if(stale!=null)transferLogicalRecord(db,stale.id,id)
            } else {
                check(db.update("clips",ContentValues().apply {
                    put("activity_at",maxOf(current.activityAt,target.activityAt))
                    if(current.sharePending)put("share_pending",1)
                },"id=?",arrayOf(selected))==1)
                check(db.update("clips",ContentValues().apply{put("state",ClipState.CANCELED.name)},"id=?",arrayOf(id))==1)
                transferLogicalRecord(db,id,selected)
            }
            db.setTransactionSuccessful()
            return selected
        } finally {
            db.endTransaction()
            changed()
        }
    }

    @Synchronized fun effective(id: String): ClipRecord? {
        var row = find(id) ?: return null
        val seen = mutableSetOf(id)
        while(row.redirectTo != null) {
            val target = row.redirectTo ?: break
            if(!seen.add(target))return null
            row = find(target) ?: return null
        }
        return row
    }

    private fun savedFileExists(row: ClipRecord): Boolean {
        val uri = row.uri?.let(Uri::parse) ?: return false
        if (uri.scheme != "content" || uri.authority != "media" || ClipGallery.pending(resolver,uri) != false) return false
        return runCatching { resolver.openInputStream(uri)?.use { it.read() >= 0 } == true }.getOrDefault(false)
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

    @Synchronized fun retry(id: String): Boolean = retryFresh(id,null)!=null

    @Synchronized fun retryRouted(id: String, cobaltEndpoint: String?): Boolean = retryFresh(id,cobaltEndpoint)!=null

    @Synchronized fun retryFresh(id: String,cobaltEndpoint:String?):String? {
        val row=effective(id)?:return null
        if(row.state !in setOf(ClipState.FAILED,ClipState.CANCELED))return null
        return createRouted(row.link,row.quality,row.sharePending,cobaltEndpoint)
    }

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


    @Synchronized fun albums(): List<ClipAlbum> =
        readableDatabase.rawQuery("SELECT id,name,created FROM albums ORDER BY created DESC,id DESC", null).use { c ->
            buildList { while(c.moveToNext()) add(ClipAlbum(c.getString(0), c.getString(1), c.getLong(2))) }
        }

    @Synchronized fun albumMemberships(): Map<String, Set<String>> =
        readableDatabase.rawQuery("SELECT album_id,clip_id FROM album_members ORDER BY album_id,clip_id", null).use { c ->
            val rows = linkedMapOf<String, MutableSet<String>>()
            while(c.moveToNext()) rows.getOrPut(c.getString(0)){ linkedSetOf() }.add(c.getString(1))
            rows.mapValues { it.value.toSet() }
        }

    @Synchronized fun albumData(): AlbumData = AlbumData(albums(), albumMemberships())

    @Synchronized fun createAlbum(rawName:String): String? {
        val name = cleanAlbumName(rawName) ?: return null
        val id=UUID.randomUUID().toString()
        val inserted=writableDatabase.insertWithOnConflict("albums",null,ContentValues().apply {
            put("id",id);put("name",name);put("name_key",albumNameKey(name));put("created",System.currentTimeMillis())
        },SQLiteDatabase.CONFLICT_IGNORE)
        return if(inserted!=-1L) { changed();id } else null
    }

    @Synchronized fun renameAlbum(id:String,rawName:String): Boolean {
        val name=cleanAlbumName(rawName)?:return false
        val changedRow=writableDatabase.updateWithOnConflict("albums",ContentValues().apply {
            put("name",name);put("name_key",albumNameKey(name))
        },"id=?",arrayOf(id),SQLiteDatabase.CONFLICT_IGNORE)==1
        if(changedRow)changed()
        return changedRow
    }

    /** Delete only the album and its links. Existing MediaStore files and clip history stay. */
    @Synchronized fun deleteAlbum(id:String):Boolean {
        val ok=writableDatabase.delete("albums","id=?",arrayOf(id))==1
        if(ok)changed()
        return ok
    }

    /** Apply explicit selection deltas atomically. Deleted/non-DONE clips cannot be resurrected,
     * and adding the same clip twice is idempotent. Do not copy any media file.
     */
    @Synchronized fun updateAlbumMembers(albumId:String,add:Set<String>,remove:Set<String>):Boolean {
        if(add.intersect(remove).isNotEmpty())return false
        val db=writableDatabase
        if(db.rawQuery("SELECT 1 FROM albums WHERE id=?",arrayOf(albumId)).use{!it.moveToFirst()})return false
        db.beginTransaction()
        try {
            remove.forEach { id -> db.delete("album_members","album_id=? AND clip_id=?",arrayOf(albumId,id)) }
            add.forEach { id ->
                val row=find(id)
                if(row?.state==ClipState.DONE && row.uri!=null) db.insertWithOnConflict("album_members",null,
                    ContentValues().apply{put("album_id",albumId);put("clip_id",id)},SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
        return true
    }

    /** One transaction for a video assigned to multiple custom albums. */
    @Synchronized fun updateClipAlbums(clipId:String,add:Set<String>,remove:Set<String>):Boolean {
        if(add.intersect(remove).isNotEmpty())return false
        val row=find(clipId)?:return false
        if(row.state!=ClipState.DONE || row.uri==null)return false
        val db=writableDatabase
        if(add.any { id -> !db.rawQuery("SELECT 1 FROM albums WHERE id=?",arrayOf(id)).use{it.moveToFirst()} })return false
        db.beginTransaction()
        try {
            remove.forEach { id -> db.delete("album_members","album_id=? AND clip_id=?",arrayOf(id,clipId)) }
            add.forEach { id -> db.insertWithOnConflict("album_members",null,
                ContentValues().apply{put("album_id",id);put("clip_id",clipId)},SQLiteDatabase.CONFLICT_IGNORE) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
        return true
    }

    companion object {
        @Volatile private var instance: ClipStore? = null
        fun get(context: Context): ClipStore = instance ?: synchronized(this) {
            instance ?: ClipStore(context.applicationContext).also { instance = it }
        }
    }
}
