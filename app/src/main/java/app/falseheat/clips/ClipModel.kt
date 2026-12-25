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
    AUTH_REQUIRED("Платформа требует входа. Приватные ролики не поддерживаются."),
    BLOCKED("Платформа не разрешила загрузку или ролик защищён."),
    NETWORK("Не удалось подключиться. Проверьте интернет и повторите."),
    UNSUPPORTED("Для этого ролика нет доступной версии со звуком."),
    STORAGE("Не удалось сохранить в галерею. Проверьте свободное место."),
    ENGINE("Не удалось запустить загрузчик. Обновите приложение."),
    INTERRUPTED("Загрузка прервана. Можно повторить.")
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
    val silent: Boolean = false
)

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
