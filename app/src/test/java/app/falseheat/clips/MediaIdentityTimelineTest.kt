package app.falseheat.clips
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
class MediaIdentityTimelineTest{
    private fun link(s:String)=(parseSharedClip(s) as LinkResult.Accepted).link
    @Test fun stableIdsOnlyWhenKnownAndAliasesCoalesce(){
        fun key(s:String)=mediaIdentity(link(s))
        assertEquals(key("https://youtu.be/abcdefghijk"),key("https://www.youtube.com/shorts/abcdefghijk?si=x"))
        assertEquals(key("https://www.instagram.com/reel/ExampleABC/"),key("https://www.instagram.com/p/ExampleABC/"))
        assertNotEquals(key("https://www.instagram.com/share/ExampleABC"),key("https://www.instagram.com/reel/ExampleABC/"))
        assertEquals(key("https://www.tiktok.com/@a/video/123456789"),key("https://www.tiktok.com/embed/123456789"))
        assertEquals(key("https://www.facebook.com/reel/123456789"),key("https://www.facebook.com/watch/?v=123456789"))
        assertNotEquals(key("https://fb.watch/abc123/"),key("https://www.facebook.com/reel/123456789"))
        assertNull(mediaIdentity(ClipLink("https://evil.example/abcdefghijk",ClipPlatform.YOUTUBE)))
    }
    @Test fun yearMonthDayAnchorsUseLocalTimeAndPreserveFeedOrdering(){
        val zone=ZoneId.of("Europe/Moscow")
        fun r(id:String,iso:String)=ClipRecord(id,link("https://youtu.be/abcdefghijk"),Quality.AUTO,ClipState.DONE,100,
            Instant.parse(iso).toEpochMilli(),0,"content://media/1",null,"video.mp4")
        val rows=listOf(r("a","2026-12-31T21:10:00Z"),r("b","2026-12-31T20:50:00Z"),r("c","2026-11-01T10:00:00Z"))
        assertEquals(listOf("2027","2026"),timelinePeriods(rows,TimelineLevel.YEARS,zone).map{it.key})
        assertEquals(listOf("2027-01","2026-12","2026-11"),timelinePeriods(rows,TimelineLevel.MONTHS,zone).map{it.key})
        assertEquals(listOf("a","b","c"),timelinePeriods(rows,TimelineLevel.ALL,zone).map{it.anchorId})
        val sections=gallerySections(rows,VideoSort.NEWEST,zone,java.time.LocalDate.of(2027,1,1))
        assertEquals(3,galleryAnchorIndex(sections,"b"))
        assertEquals(2,galleryKeyIndex(sections,"date-2026-12-31"))
        assertEquals(3,galleryKeyIndex(sections,"b"))
        assertNull(galleryKeyIndex(sections,"missing"))
    }
}
