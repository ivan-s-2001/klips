package app.falseheat.clips

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.coroutines.coroutineContext

private val fileDate = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
internal fun galleryName(record: ClipRecord): String =
    "Klips_${Instant.ofEpochMilli(record.created).atZone(ZoneId.systemDefault()).format(fileDate)}_${record.id.replace("-", "").take(12)}.mp4"

internal data class GalleryReservation(val uri: Uri, val displayName: String)

internal object ClipGallery {
    val collection: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Android 15 may return the same pending row for repeated name+path inserts by one
     * owner. Each reserve gets a unique physical name before insertion, independent of title.
     */
    fun reserve(resolver: ContentResolver, name: String): GalleryReservation {
        val stem = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
            .trim('.', '-', '_').ifBlank { "Klips" }
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val uniqueName = "${stem}_$suffix.mp4"
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, uniqueName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Клипс")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }) ?: throw java.io.IOException("Gallery reservation failed")
        val actualName = runCatching {
            resolver.query(includePending(uri), arrayOf(MediaStore.Video.Media.DISPLAY_NAME), pendingArgs(), null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uniqueName
        return GalleryReservation(uri, actualName)
    }

    suspend fun copy(resolver: ContentResolver, uri: Uri, source: File) = withContext(Dispatchers.IO) {
        resolver.openOutputStream(uri, "w")?.use { out ->
            source.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.flush()
            }
        } ?: throw java.io.IOException("Gallery write failed")
    }

    private fun pendingArgs() = Bundle().apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
    }

    /** Android 11+ excludes pending media from default operations; Android 10 uses URI inclusion. */
    @Suppress("DEPRECATION")
    private fun includePending(uri: Uri): Uri =
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) MediaStore.setIncludePending(uri) else uri

    fun publish(resolver: ContentResolver, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        val count = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            resolver.update(uri, values, pendingArgs())
        else resolver.update(includePending(uri), values, null, null)
        if (count != 1) throw java.io.IOException("Gallery publication failed")
    }

    fun pending(resolver: ContentResolver, uri: Uri): Boolean? = runCatching {
        resolver.query(includePending(uri), arrayOf(MediaStore.Video.Media.IS_PENDING), pendingArgs(), null)?.use {
            if (it.moveToFirst()) it.getInt(0) != 0 else null
        }
    }.getOrNull()

    fun deletePending(resolver: ContentResolver, uri: Uri) {
        if (pending(resolver, uri) == true) runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val match = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY) }
                resolver.delete(uri, match)
            } else resolver.delete(includePending(uri), "${MediaStore.Video.Media.IS_PENDING}=1", null)
        }
    }

    fun viewIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Sending a real content URI, not a URL/text. Klips receives only text/plain shares. */
    fun shareIntent(resolver: ContentResolver, uri: Uri): Intent {
        val payload = Intent(Intent.ACTION_SEND).setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        payload.clipData = ClipData.newUri(resolver, "Видео Клипс", uri)
        return Intent.createChooser(payload, "Поделиться видео")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = payload.clipData }
    }

    /** Only records saved by Klips may be deleted. No broad gallery permission. */
    suspend fun deleteSaved(context: Context, id: String): Boolean = withContext(Dispatchers.IO) {
        val store = ClipStore.get(context)
        val row = store.find(id) ?: return@withContext false
        if (row.redirectTo != null || row.state != ClipState.DONE || row.uri == null) return@withContext false
        val uri = Uri.parse(row.uri)
        if (uri.scheme != "content" || uri.authority != "media") return@withContext false
        val resolver = context.contentResolver
        val removed = runCatching {
            resolver.delete(uri, null, null) == 1 || resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { !it.moveToFirst() } == true
        }.getOrDefault(false)
        removed && store.forget(id)
    }

    fun share(context: Context, uri: Uri): Boolean = runCatching {
        context.startActivity(shareIntent(context.contentResolver, uri)); true
    }.getOrDefault(false)

    fun shareMultipleIntent(resolver: ContentResolver, uris: List<Uri>): Intent {
        require(uris.isNotEmpty() && uris.size <= 200 && uris.distinct().size==uris.size)
        require(uris.all{it.scheme=="content"&&it.authority=="media"&&pending(resolver,it)==false})
        if(uris.size==1)return shareIntent(resolver,uris.single())
        val data=ClipData.newUri(resolver,"Видео Клипс",uris.first())
        uris.drop(1).forEach{data.addItem(ClipData.Item(it))}
        val payload=Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/mp4")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM,ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply{clipData=data}
        return Intent.createChooser(payload,"Поделиться видео")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply{clipData=data}
    }

    suspend fun shareMultiple(context: Context, uris: List<Uri>): Boolean {
        return try{
            val chooser=withContext(Dispatchers.IO){shareMultipleIntent(context.contentResolver,uris)}
            withContext(Dispatchers.Main){context.startActivity(chooser)}
            true
        } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(_:Exception){false}
    }

    fun open(context: Context, uri: Uri): Boolean = runCatching {
        context.startActivity(viewIntent(uri)); true
    }.getOrDefault(false)
}
