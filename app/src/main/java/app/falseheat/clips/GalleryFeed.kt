package app.falseheat.clips

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class GalleryGridMode(val label: String) {
    COMPACT("Компактно"), LARGE("Крупнее")
}
internal enum class GalleryFilter(val label: String, val platform: ClipPlatform? = null) {
    ALL("Все источники"), YOUTUBE("YouTube", ClipPlatform.YOUTUBE),
    INSTAGRAM("Instagram", ClipPlatform.INSTAGRAM), TIKTOK("TikTok", ClipPlatform.TIKTOK),
    FACEBOOK("Facebook", ClipPlatform.FACEBOOK), OTHER("Другие")
}

internal fun matchesGalleryFilter(link: ClipLink, filter: GalleryFilter): Boolean =
    when (filter) {
        GalleryFilter.ALL -> true
        GalleryFilter.OTHER -> sourcePlatformForBadge(link) == null
        else -> sourcePlatformForBadge(link) == filter.platform
    }

internal fun filteredGalleryVideos(records: List<ClipRecord>, query: String, sort: VideoSort, filter: GalleryFilter): List<ClipRecord> =
    libraryVideos(records, query, sort).filter { matchesGalleryFilter(it.link, filter) }

internal data class GallerySection(val key: String, val label: String?, val records: List<ClipRecord>)

/** Use durable activity/add time, never updated (which changes on later share).
 * Caller provides already sorted and filtered records. Title sort is intentionally
 * flat, while chronology gets stable local-date headings.
 */
internal fun gallerySections(records: List<ClipRecord>, sort: VideoSort,
    zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): List<GallerySection> {
    if (sort == VideoSort.TITLE) return if (records.isEmpty()) emptyList() else listOf(GallerySection("title", null, records))
    val locale = Locale.forLanguageTag("ru-RU")
    return records.groupBy { Instant.ofEpochMilli(it.activityAt).atZone(zone).toLocalDate() }
        .map { (date, rows) ->
            val label = when {
                date == today -> "Сегодня"
                date == today.minusDays(1) -> "Вчера"
                date.year == today.year -> date.format(DateTimeFormatter.ofPattern("d MMMM", locale))
                else -> date.format(DateTimeFormatter.ofPattern("d MMMM uuuu", locale))
            }
            GallerySection(date.toString(), label, rows)
        }
}

internal fun adjacentGalleryId(orderedIds: List<String>, current: String, direction: Int): String? {
    if (direction !in listOf(-1,1)) return null
    val currentIndex = orderedIds.indexOf(current)
    return if (currentIndex < 0) null else orderedIds.getOrNull(currentIndex + direction)
}

internal fun filteredGalleryFeed(records:List<ClipRecord>,query:String,sort:VideoSort,filter:GalleryFilter):List<ClipRecord> {
    val text=query.trim().lowercase(Locale.ROOT)
    val visible=records.filter{it.redirectTo==null&&it.state!=ClipState.CANCELED&&
        matchesGalleryFilter(it.link,filter)&&(text.isEmpty()||listOf(it.displayTitle,it.link.platform.label,it.link.url).any{v->v.lowercase(Locale.ROOT).contains(text)})}
    return when(sort){
        VideoSort.NEWEST->visible.sortedWith(compareByDescending<ClipRecord>{it.activityAt}.thenByDescending{it.id})
        VideoSort.OLDEST->visible.sortedWith(compareBy<ClipRecord>{it.activityAt}.thenBy{it.id})
        VideoSort.TITLE->visible.sortedWith(compareBy<ClipRecord>{it.displayTitle.lowercase(Locale.ROOT)}.thenByDescending{it.activityAt})
    }
}
