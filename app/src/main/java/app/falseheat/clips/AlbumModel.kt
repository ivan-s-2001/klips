package app.falseheat.clips

import java.util.Locale

internal data class ClipAlbum(val id:String,val name:String,val created:Long)
internal data class AlbumData(val albums:List<ClipAlbum> = emptyList(),val memberships:Map<String,Set<String>> = emptyMap())
internal data class LibraryAlbum(val key:String,val title:String,val records:List<ClipRecord>,val customId:String? = null,
    val source:GalleryFilter?=null)

internal fun cleanAlbumName(raw:String):String? {
    val name=raw.trim().replace(Regex("\\s+")," ")
    return name.takeIf { it.isNotBlank() && it.length<=60 && it.none { ch -> ch.isISOControl() } }
}
internal fun albumNameKey(clean:String):String = clean.lowercase(Locale.ROOT)

internal fun libraryAlbums(records:List<ClipRecord>,data:AlbumData):List<LibraryAlbum> {
    val saved=libraryVideos(records,"",VideoSort.NEWEST)
    val automatic=GalleryFilter.entries.filter { it!=GalleryFilter.ALL }.mapNotNull { source ->
        val matches=saved.filter{matchesGalleryFilter(it.link,source)}
        if(matches.isEmpty())null else LibraryAlbum("source/${source.name}",source.label,matches,source=source)
    }
    val custom=data.albums.map { album ->
        val ids=data.memberships[album.id].orEmpty()
        LibraryAlbum("custom/${album.id}",album.name,saved.filter{it.id in ids},customId=album.id)
    }
    return automatic+custom
}
