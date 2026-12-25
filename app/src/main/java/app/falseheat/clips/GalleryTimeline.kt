package app.falseheat.clips
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class TimelineLevel(val label:String){ALL("Все"),MONTHS("Месяцы"),YEARS("Годы")}
internal data class TimelinePeriod(val key:String,val label:String,val records:List<ClipRecord>){
    val anchorId:String get()=records.first().id
}
/** One chronological feed with local-date anchors. The caller supplies
 * current ordering and the durable feed timestamp (activity, not progress).
 */
internal fun timelinePeriods(records:List<ClipRecord>,level:TimelineLevel,zone:ZoneId=ZoneId.systemDefault(),
    timestamp:(ClipRecord)->Long={it.created}):List<TimelinePeriod>{
    val locale=Locale.forLanguageTag("ru-RU")
    fun date(r:ClipRecord)=Instant.ofEpochMilli(timestamp(r)).atZone(zone).toLocalDate()
    return when(level){
        TimelineLevel.ALL->records.groupBy(::date).map{(d,rs)->TimelinePeriod(d.toString(),d.format(DateTimeFormatter.ofPattern("d MMMM uuuu",locale)),rs)}
        TimelineLevel.MONTHS->records.groupBy{YearMonth.from(date(it))}.map{(m,rs)->TimelinePeriod(m.toString(),m.format(DateTimeFormatter.ofPattern("LLLL uuuu",locale)),rs)}
        TimelineLevel.YEARS->records.groupBy{date(it).year}.map{(y,rs)->TimelinePeriod(y.toString(),y.toString(),rs)}
    }
}
/** Index including date headers in the same lazy feed. */
internal fun galleryAnchorIndex(sections:List<GallerySection>,id:String):Int?{
    var offset=0
    for(section in sections){
        if(section.label!=null)offset++
        val i=section.records.indexOfFirst{it.id==id}
        if(i>=0)return offset+i
        offset+=section.records.size
    }
    return null
}

/** Stable grid key index, including chronological headers, for density changes. */
internal fun galleryKeyIndex(sections:List<GallerySection>,key:String):Int?{
    var offset=0
    for(section in sections){
        if(section.label!=null){
            if(key=="date-${section.key}")return offset
            offset++
        }
        val index=section.records.indexOfFirst{it.id==key}
        if(index>=0)return offset+index
        offset+=section.records.size
    }
    return null
}
