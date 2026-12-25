package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private fun record(id: String, title: String?, date: Long, state: ClipState = ClipState.DONE) =
        ClipRecord(id, ClipLink("https://www.youtube.com/watch?v=abcdefghijk", ClipPlatform.YOUTUBE), Quality.AUTO,
            state, 100, date, date, "content://media/$id", null, null, false, title, 65, 1080, 1920)
    @Test fun libraryFiltersOnlyCompletedAndSearchesRealTitle() {
        val rows = listOf(record("1", "Море", 1), record("2", "Город", 2), record("3", "Море", 3, ClipState.ACTIVE))
        assertEquals(listOf("1"), libraryVideos(rows, "море", VideoSort.NEWEST).map { it.id })
        assertEquals(listOf("2", "1"), libraryVideos(rows, "youtube", VideoSort.NEWEST).map { it.id })
        assertEquals(listOf("1", "2"), libraryVideos(rows, "", VideoSort.OLDEST).map { it.id })
        assertEquals(listOf("2", "1"), libraryVideos(rows, "", VideoSort.TITLE).map { it.id })
        assertEquals("1:05", rows[0].durationLabel)
        assertEquals(1080f / 1920, rows[0].aspectRatio, .001f)
    }
}
