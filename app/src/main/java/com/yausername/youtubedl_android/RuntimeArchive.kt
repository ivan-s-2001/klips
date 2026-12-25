/*
 * Klips self-built runtime extraction. GPL-3.0-or-later.
 * Replaces the pinned upstream wrapper's size-based ZipUtils extraction.
 * Input archives and relative symlinks are verified at build and runtime.
 */
package com.yausername.youtubedl_android

import android.content.Context
import android.system.Os
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

internal object RuntimeArchive {
    private const val MAX_TOTAL = 250L * 1024 * 1024
    private const val MAX_SINGLE = 100L * 1024 * 1024
    private const val MAX_ENTRIES = 10_000

    internal fun safePath(name: String): Boolean {
        if (name.length !in 4..1024 || !name.startsWith("usr/") || name.contains('\\') || name.any { it.isISOControl() }) return false
        val parts = name.trimEnd('/').split('/')
        return parts.all { it.isNotEmpty() && it != "." && it != ".." }
    }

    internal fun safeAlias(target: String): Boolean =
        target.length in 1..255 && !target.startsWith('/') && !target.contains('\\') &&
            target.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
            target.none { it.isISOControl() }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    internal fun layout(context: Context): JSONObject =
        JSONObject(context.assets.open("selfbuilt-runtime-layout.json").bufferedReader().use { it.readText() })

    internal fun verifyExecutable(file: File, expected: String) {
        check(expected.matches(Regex("[a-f0-9]{64}")) && file.isFile && file.canExecute() && sha256(file) == expected) {
            "Invalid source-built executable: ${file.name}"
        }
    }

    private fun contained(root: File, relative: String): File {
        val file = File(root, relative)
        check(file.canonicalPath.startsWith(root.canonicalPath + File.separator)) { "Runtime path escapes destination" }
        return file
    }

    private fun copyBounded(input: InputStream, target: File, bytes: Long) {
        check(bytes in 0..MAX_SINGLE)
        check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(64 * 1024)
            var copied = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                copied += n
                check(copied <= bytes) { "Runtime file expands beyond declared length" }
                output.write(buffer, 0, n)
            }
            check(copied == bytes) { "Truncated runtime file" }
        }
    }

    @Synchronized
    internal fun install(packages: File, nativeDir: File, layout: JSONObject, name: String, archiveName: String, required: List<String>): File {
        val description = layout.getJSONObject(archiveName)
        val hash = description.getString("sha256")
        val archive = File(nativeDir, archiveName)
        check(hash.matches(Regex("[a-f0-9]{64}")) && archive.isFile && sha256(archive) == hash) { "Runtime archive checksum mismatch" }
        val ali = description.getJSONObject("aliases")
        val aliases = ali.keys().asSequence().associateWith { ali.getString(it) }
        check(aliases.all { (key, target) -> safePath(key) && safeAlias(target) })
        check(packages.mkdirs() || packages.isDirectory)
        val dest = contained(packages, "$name-${hash.take(16)}")
        fun complete(root: File): Boolean = runCatching {
            root.isDirectory && File(root, ".complete-sha256").readText() == hash &&
                required.all { contained(root, it).isFile }
        }.getOrDefault(false)
        if (complete(dest)) return dest
        // Only our content-hash-specific runtime cache is replaced; no user data.
        if (dest.exists()) check(dest.deleteRecursively())
        val temp = contained(packages, ".$name-${UUID.randomUUID()}.tmp")
        check(temp.mkdir())
        try {
            val seen = HashSet<String>()
            val pending = ArrayList<Pair<File, String>>()
            var total = 0L
            ZipFile(archive).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val path = entry.name
                    check(safePath(path) && seen.add(path.trimEnd('/')) && seen.size <= MAX_ENTRIES)
                    val target = contained(temp, path)
                    if (entry.isDirectory) {
                        check(path !in aliases && (target.mkdirs() || target.isDirectory))
                    } else {
                        check(entry.size in 0..MAX_SINGLE)
                        total += entry.size
                        check(total <= MAX_TOTAL)
                        val alias = aliases[path]
                        if (alias != null) {
                            check(entry.size == alias.toByteArray(Charsets.UTF_8).size.toLong() && entry.size <= 255)
                            val payload = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                            check(payload == alias)
                            pending.add(target to alias)
                        } else {
                            zip.getInputStream(entry).use { copyBounded(it, target, entry.size) }
                        }
                    }
                }
            }
            check(pending.size == aliases.size)
            // Files and dirs exist first. Every symlink is a relative, verified
            // alias to a real file inside the same archive, never another link.
            for ((target, alias) in pending) {
                check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)
                val existing = File(target.parentFile, alias)
                check(existing.isFile && existing.canonicalPath.startsWith(temp.canonicalPath + File.separator))
                check(!target.exists())
                Os.symlink(alias, target.absolutePath)
            }
            check(required.all { contained(temp, it).isFile })
            FileOutputStream(File(temp, ".complete-sha256")).use { stream ->
                stream.write(hash.toByteArray(Charsets.UTF_8)); stream.fd.sync()
            }
            check(temp.renameTo(dest)) { "Unable to install runtime cache" }
            check(complete(dest))
            return dest
        } finally {
            if (temp.exists()) temp.deleteRecursively()
        }
    }
}
