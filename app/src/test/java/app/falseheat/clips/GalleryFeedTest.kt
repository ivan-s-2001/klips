package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant

class GalleryFeedTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026,12,25)
    private fun row(id: String, date: String, title: String, platform: ClipPlatform, url: String): ClipRecord =
        ClipRecord(id, ClipLink(url,platform), Quality.AUTO, ClipState.DONE, 100,
            Instant.parse(date).toEpochMilli(), Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(), "content://media/$id", null, "$id.mp4", title=title)
    @Test fun chronologicalHeadingsUseAddedDateNotReshareTimestamp() {
        val records = listOf(
            row("new","2026-12-24T21:05:00Z","Б",ClipPlatform.YOUTUBE,"https://youtu.be/abcdefghijk"),
            row("prev","2026-12-24T12:00:00Z","А",ClipPlatform.INSTAGRAM,"https://www.instagram.com/share/ExampleToken9"),
            row("old","2025-12-22T12:00:00Z","В",ClipPlatform.TIKTOK,"https://vt.tiktok.com/ExampleToken9/"))
        val newest=filteredGalleryVideos(records,"",VideoSort.NEWEST,GalleryFilter.ALL)
        assertEquals(listOf("Сегодня","Вчера","22 декабря 2025"),gallerySections(newest,VideoSort.NEWEST,zone,today).map{it.label})
        val oldest=filteredGalleryVideos(records,"",VideoSort.OLDEST,GalleryFilter.ALL)
        assertEquals(listOf("22 декабря 2025","Вчера","Сегодня"),gallerySections(oldest,VideoSort.OLDEST,zone,today).map{it.label})
        val title=filteredGalleryVideos(records,"",VideoSort.TITLE,GalleryFilter.ALL)
        assertEquals(listOf("prev","new","old"),title.map{it.id})
        assertNull(gallerySections(title,VideoSort.TITLE,zone,today).single().label)
    }
    @Test fun filterAndNavigationUseOnlyRealSourceAndCurrentOrder() {
        val records=listOf(row("a","2026-12-24T12:00:00Z","Первый",ClipPlatform.YOUTUBE,"https://youtu.be/abcdefghijk"),
            row("b","2026-12-25T12:00:00Z","Второй",ClipPlatform.INSTAGRAM,"https://www.instagram.com/share/ExampleToken9"),
            row("invalid","2026-12-25T10:00:00Z","YouTube",ClipPlatform.YOUTUBE,"https://example.com/youtube"))
        assertEquals(listOf("a"),filteredGalleryVideos(records,"",VideoSort.NEWEST,GalleryFilter.YOUTUBE).map{it.id})
        assertEquals(listOf("invalid"),filteredGalleryVideos(records,"",VideoSort.NEWEST,GalleryFilter.OTHER).map{it.id})
        assertTrue(filteredGalleryVideos(records,"Второй",VideoSort.NEWEST,GalleryFilter.YOUTUBE).isEmpty())
        val ids=filteredGalleryVideos(records,"",VideoSort.NEWEST,GalleryFilter.ALL).map{it.id}
        assertEquals("invalid",adjacentGalleryId(ids,"b",1))
        assertEquals("b",adjacentGalleryId(ids,"invalid",-1))
        assertNull(adjacentGalleryId(ids,"b",-1))
        assertNull(adjacentGalleryId(ids,"a",1))
        assertNull(adjacentGalleryId(ids,"missing",1))
    }
}
