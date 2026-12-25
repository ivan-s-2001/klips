package app.falseheat.clips

import org.junit.Assert.*
import org.junit.Test

class AlbumModelTest {
    private fun record(id:String,url:String,platform:ClipPlatform)=ClipRecord(id,ClipLink(url,platform),Quality.AUTO,ClipState.DONE,100,
        100L,101L,"content://media/$id",null,"$id.mp4")
    @Test fun sourceCollectionsNeverDuplicateOrInventSourcesAndCustomCollectionsAreIndependent() {
        val records=listOf(record("a","https://youtu.be/abcdefghijk",ClipPlatform.YOUTUBE),
            record("b","https://www.instagram.com/share/ExampleToken9",ClipPlatform.INSTAGRAM),
            record("unknown","https://example.com/youtube",ClipPlatform.YOUTUBE))
        val data=AlbumData(listOf(ClipAlbum("x","Свои",1),ClipAlbum("y","Ещё",2)),mapOf("x" to setOf("a","b"),"y" to setOf("a","missing")))
        val albums=libraryAlbums(records,data)
        assertEquals(setOf("source/YOUTUBE","source/INSTAGRAM","source/OTHER","custom/x","custom/y"),albums.map{it.key}.toSet())
        assertEquals(listOf("unknown"),albums.single{it.key=="source/OTHER"}.records.map{it.id})
        assertEquals(setOf("a","b"),albums.single{it.key=="custom/x"}.records.map{it.id}.toSet())
        assertEquals(listOf("a"),albums.single{it.key=="custom/y"}.records.map{it.id})
        assertFalse(albums.any{it.key=="source/TIKTOK"})
    }
    @Test fun namesAreTrimmedNormalizedAndBounded() {
        assertEquals("Наш альбом",cleanAlbumName("  Наш   альбом "))
        assertEquals("семья",albumNameKey("Семья"))
        assertNull(cleanAlbumName("  "))
        assertNull(cleanAlbumName("x".repeat(61)))
        assertNull(cleanAlbumName("Н\u0000азвание"))
    }
}
