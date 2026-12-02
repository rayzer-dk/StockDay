package dk.stockday.app

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class HistoryPeriod(val title:String,val range:String,val interval:String,val ttlMs:Long){
    DAY("День","1d","5m",60_000),
    MONTH("Месяц","1mo","1d",300_000),
    QUARTER("Квартал","3mo","1d",300_000),
    YEAR("Год","1y","1d",900_000),
    ALL("Всё время","max","1mo",3_600_000)
}
data class HistoryPoint(val time:Long,val price:Double)
data class PriceHistory(val period:HistoryPeriod,val currency:String,val zone:String,val points:List<HistoryPoint>){
    val percent:Double? get()=points.firstOrNull()?.price?.takeIf{it>0}?.let{first->points.lastOrNull()?.price?.let{(it/first-1)*100}}?.takeIf{it.isFinite()}
    fun date(index:Int):String {
        val point=points[index]
        val tz=runCatching{ZoneId.of(zone)}.getOrDefault(ZoneOffset.UTC)
        val format=when(period){HistoryPeriod.DAY->"dd.MM HH:mm";HistoryPeriod.ALL->"MM.yyyy";else->"dd.MM.yyyy"}
        return DateTimeFormatter.ofPattern(format,Locale.ROOT).format(Instant.ofEpochSecond(point.time).atZone(tz))
    }
}
object HistoryPolicy {
    fun points(times:List<Long>,closes:List<Double?>):List<HistoryPoint> =
        times.zip(closes).mapNotNull{(time,price)->if(time>0&&price!=null&&price.isFinite()&&price>=0)HistoryPoint(time,price) else null}.distinctBy{it.time}.sortedBy{it.time}
}
