package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

private const val REPO = "https://github.com/ivan-s-2001/klips"
private const val META = "$REPO/releases/latest/download/update.json"
private const val PACKAGE = "app.falseheat.clips"
private val versionPattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
private val hashPattern = Regex("[0-9a-f]{64}")
private val allowedHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

internal data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val certificateSha256: String
)

internal fun parseUpdate(json: JSONObject, installedCode: Long, installedCert: String): UpdateInfo? {
    val code = json.getLong("versionCode")
    val version = json.getString("versionName")
    val hash = json.getString("sha256")
    val size = json.getLong("size")
    val cert = json.getString("certificateSha256")
    val url = json.getString("url")
    require(versionPattern.matches(version) && version.length <= 24)
    require(hashPattern.matches(hash) && hashPattern.matches(cert) && cert == installedCert)
    require(json.getString("packageName") == PACKAGE)
    require(json.optString("channel", "stable") == "stable")
    require(size in 1_000_000L..500_000_000L)
    require(url == "$REPO/releases/download/v$version/Klips-$version.apk")
    require(code in 1..Int.MAX_VALUE.toLong())
    return if (code > installedCode) UpdateInfo(code, version, url, hash, size, cert) else null
}

/** Follow only HTTPS redirects to GitHub's documented release CDN. No credentials or tokens. */
private fun connect(address: String): HttpURLConnection {
    var url = URI(address)
    repeat(5) {
        require(url.scheme == "https" && url.host in allowedHosts && url.userInfo == null && url.port in setOf(-1, 443))
        val connection = url.toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 12_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Klips-Android/${BuildConfig.VERSION_NAME}")
        val code = connection.responseCode
        if (code in 300..399) {
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            require(!location.isNullOrBlank())
            url = url.resolve(location)
        } else {
            if (code != 200) { connection.disconnect(); throw java.io.IOException("Release endpoint unavailable") }
            return connection
        }
    }
    throw java.io.IOException("Too many redirects")
}

private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it.toInt() and 0xff) }

@Suppress("DEPRECATION")
private fun installedSigner(context: Context): String {
    val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    return sha256(requireNotNull(info.signingInfo).apkContentsSigners.single().toByteArray())
}

@Suppress("DEPRECATION")
private fun verifyDownloaded(context: Context, file: File, update: UpdateInfo): Boolean = runCatching {
    if (!file.isFile || file.length() != update.size) return@runCatching false
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    if (hash != update.sha256) return@runCatching false
    val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES) ?: return@runCatching false
    info.packageName == PACKAGE && info.longVersionCode == update.versionCode && info.longVersionCode > BuildConfig.VERSION_CODE &&
        info.versionName == update.versionName && sha256(requireNotNull(info.signingInfo).apkContentsSigners.single().toByteArray()) ==
        installedSigner(context) && update.certificateSha256 == installedSigner(context)
}.getOrDefault(false)

internal object Updates {
    /** Debug packages deliberately cannot consume the release channel. */
    fun available(context: Context) = !BuildConfig.DEBUG && context.packageName == PACKAGE

    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!available(context)) return@withContext null
        val connection = connect(META)
        val data = try {
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(out.size() + n <= 65_536)
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } finally { connection.disconnect() }
        require(data.size <= 65_536)
        parseUpdate(JSONObject(data.toString(Charsets.UTF_8)), BuildConfig.VERSION_CODE.toLong(), installedSigner(context))
    }

    suspend fun download(context: Context, update: UpdateInfo, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        check(available(context) && update.certificateSha256 == installedSigner(context))
        val dir = File(context.cacheDir, "updates")
        check(dir.mkdirs() || dir.isDirectory)
        val apk = File(dir, "Klips-${update.versionName}.apk")
        if (verifyDownloaded(context, apk, update)) return@withContext apk
        val tmp = File(dir, "Klips-${update.versionName}.pending.apk")
        val connection = connect(update.url)
        try {
            val declared = connection.contentLengthLong
            require(declared < 0L || declared == update.size)
            var copied = 0L
            var previous = -1
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        copied += n
                        require(copied <= update.size)
                        output.write(buffer, 0, n)
                        val p = (copied * 100 / update.size).toInt()
                        if (p != previous) { previous = p; progress(p) }
                    }
                    output.fd.sync()
                }
            }
            require(copied == update.size && verifyDownloaded(context, tmp, update))
            require(tmp.renameTo(apk) && verifyDownloaded(context, apk, update))
            apk
        } finally {
            connection.disconnect()
            tmp.delete()
        }
    }

    /** Must be explicitly triggered after verification; Android's own installer confirms update.
     * The app never contains an install token or requests a silent install. */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openPermission(context: Context): Boolean = runCatching {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        true
    }.getOrDefault(false)

    suspend fun install(context: Context, file: File, update: UpdateInfo): Boolean {
        if (!available(context) || !canInstall(context)) return false
        val verified = withContext(Dispatchers.IO) { verifyDownloaded(context, file, update) }
        if (!verified) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updatefiles", file)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        }.getOrDefault(false)
    }
}
