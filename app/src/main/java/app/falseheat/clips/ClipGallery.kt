package app.falseheat.clips

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.coroutineContext

private val fileDate = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
internal fun galleryName(record: ClipRecord): String =
    "Klips_${Instant.ofEpochMilli(record.created).atZone(ZoneId.systemDefault()).format(fileDate)}_${record.id.replace("-", "").take(12)}.mp4"

internal object ClipGallery {
    val collection: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** MediaStore owns visibility and unique naming. No legacy storage permission or scanner. */
    fun reserve(resolver: ContentResolver, name: String): Uri =
        resolver.insert(collection, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Клипс")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }) ?: throw java.io.IOException("Gallery reservation failed")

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

    fun publish(resolver: ContentResolver, uri: Uri) {
        if (resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) != 1) throw java.io.IOException("Gallery publication failed")
    }

    fun pending(resolver: ContentResolver, uri: Uri): Boolean? = runCatching {
        resolver.query(uri, arrayOf(MediaStore.Video.Media.IS_PENDING), null, null, null)?.use {
            if (it.moveToFirst()) it.getInt(0) != 0 else null
        }
    }.getOrNull()

    fun deletePending(resolver: ContentResolver, uri: Uri) {
        if (pending(resolver, uri) == true) runCatching { resolver.delete(uri, null, null) }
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
        if (row.state != ClipState.DONE || row.uri == null) return@withContext false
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

    fun open(context: Context, uri: Uri): Boolean = runCatching {
        context.startActivity(viewIntent(uri)); true
    }.getOrDefault(false)
}
