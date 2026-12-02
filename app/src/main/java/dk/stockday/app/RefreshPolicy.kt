package dk.stockday.app
object RefreshPolicy{
    fun due(symbols:List<String>,fetched:Map<String,Long>,now:Long,ttl:Long):List<String> = symbols.mapNotNull(Core::symbol).distinct().filter{now-(fetched[it]?:0L)>=ttl}.sortedBy{fetched[it]?:0L}
    fun fallback(symbols:List<String>,cursor:Int,max:Int):List<String>{if(symbols.isEmpty()||max<=0)return emptyList();val i=Math.floorMod(cursor,symbols.size);return (symbols.drop(i)+symbols.take(i)).take(max)}
}
