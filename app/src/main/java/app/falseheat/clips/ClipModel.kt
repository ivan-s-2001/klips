package app.falseheat.clips

enum class Quality(val label: String, val resolution: Int?) {
    AUTO("Авто", null), FHD("1080p", 1080), HD("720p", 720)
}

enum class ClipState {
    QUEUED, ACTIVE, PUBLISHING, DONE, FAILED, CANCELED;
    val terminal get() = this == DONE || this == FAILED || this == CANCELED
}

enum class ClipError(val label: String) {
    UNAVAILABLE("Ролик недоступен или ссылка устарела."),
    SHARE_LINK("Не удалось открыть короткую ссылку. Скопируйте прямую ссылку на ролик."),
    AUTH_REQUIRED("Платформа требует входа. Приватные ролики не поддерживаются."),
    BLOCKED("Платформа не разрешила загрузку или ролик защищён."),
    NETWORK("Не удалось подключиться. Проверьте интернет и повторите."),
    UNSUPPORTED("Для этого ролика нет доступной версии со звуком."),
    STORAGE("Не удалось сохранить в галерею. Проверьте свободное место."),
    SIZE_LIMIT("Ролик превышает ограничение 500 МБ."),
    ENGINE("Не удалось запустить загрузчик. Обновите приложение."),
    BACKGROUND_START("Android не разрешил фоновую загрузку. Откройте Клипс и повторите."),
    INTERRUPTED("Загрузка прервана. Можно повторить."),
    COBALT_CONFIG("Сервер Cobalt изменён. Проверьте настройки и повторите."),
    COBALT_RESPONSE("Cobalt не вернул готовый ролик. Проверьте сервер."),
    COBALT_MULTIPLE("В публикации несколько файлов. Откройте нужный ролик.")
}

data class ClipRecord(
    val id: String,
    val link: ClipLink,
    val quality: Quality,
    val state: ClipState,
    val progress: Int,
    val created: Long,
    val updated: Long,
    val uri: String?,
    val error: ClipError?,
    val fileName: String?,
    val silent: Boolean = false,
    val title: String? = null,
    val durationSeconds: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val sharePending: Boolean = false,
    val cobaltEndpoint: String? = null,
    val activityAt: Long = created,
    val mediaKey: String? = null,
    val redirectTo: String? = null
) {
    val displayTitle: String get() = title?.takeIf { it.isNotBlank() } ?: link.platform.label
    val aspectRatio: Float get() = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.55f, 1.9f) else 9f / 16f
    val durationLabel: String? get() = durationSeconds.takeIf { it > 0 }?.let {
        "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60)
    }
}

/** No shell is built; only fixed options and a single canonical video URL are passed to yt-dlp.
 * Audio-only, playlists, subtitle files, cookies, credentials and download-protection overrides
 * are intentionally not supported. The output must later pass a real video+audio media probe. */
fun formatOptions(quality: Quality, progressive: Boolean = false): List<Pair<String, String?>> = buildList {
    add("--no-playlist" to null)
    add("--playlist-end" to "1")
    add("--no-live-from-start" to null)
    add("--match-filters" to "!is_live & duration <=? 600")
    add("--no-mtime" to null)
    add("--ignore-config" to null)
    add("--no-continue" to null)
    add("--no-overwrites" to null)
    add("--no-cache-dir" to null)
    add("--socket-timeout" to "20")
    add("--retries" to "2")
    add("--fragment-retries" to "2")
    add("--max-filesize" to "500M")
    add("--newline" to null)
    add("-f" to if (progressive) "b[ext=mp4][acodec!=none]/best*[ext=mp4]"
        else "bv[ext=mp4]+ba[ext=m4a]/b[ext=mp4][acodec!=none]/bv+ba/b[acodec!=none]/best*[ext=mp4]")
    add("--merge-output-format" to "mp4")
    add("--remux-video" to "mp4")
    quality.resolution?.let { add("--format-sort" to "res:$it,vcodec:h264,acodec:aac") }
}

enum class VideoSort(val label: String) { NEWEST("Сначала новые"), OLDEST("Сначала старые"), TITLE("По названию") }

fun libraryVideos(records: List<ClipRecord>, query: String, sort: VideoSort): List<ClipRecord> {
    val q = query.trim().lowercase(java.util.Locale.ROOT)
    val visible = records.filter { it.redirectTo == null && it.state == ClipState.DONE && it.uri != null &&
        (q.isEmpty() || listOf(it.displayTitle, it.link.platform.label, it.link.url).any { value -> value.lowercase(java.util.Locale.ROOT).contains(q) }) }
    return when (sort) {
        VideoSort.NEWEST -> visible.sortedWith(compareByDescending<ClipRecord> { it.activityAt }.thenByDescending { it.id })
        VideoSort.OLDEST -> visible.sortedWith(compareBy<ClipRecord> { it.activityAt }.thenBy { it.id })
        VideoSort.TITLE -> visible.sortedWith(compareBy<ClipRecord> { it.displayTitle.lowercase(java.util.Locale.ROOT) }.thenByDescending { it.activityAt })
    }
}

/** Resolve only durable alias IDs; missing targets and cycles never expose wrong files. */
internal fun effectiveGalleryRecord(records: List<ClipRecord>, id: String): ClipRecord? {
    var row = records.firstOrNull { it.id == id } ?: return null
    val seen = mutableSetOf(id)
    while (row.redirectTo != null) {
        val next = row.redirectTo ?: break
        if (!seen.add(next)) return null
        row = records.firstOrNull { it.id == next } ?: return null
    }
    return row
}
