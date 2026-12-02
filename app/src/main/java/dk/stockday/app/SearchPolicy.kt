package dk.stockday.app

import java.util.Locale

data class SearchHit(val symbol:String,val name:String,val exchange:String,val quote:Quote?=null)
object SearchPolicy {
    const val LIMIT=10
    const val FALLBACK_LIMIT=4
    const val TTL=60_000L
    fun rank(hits:List<SearchHit>,query:String):List<SearchHit>{
        val q=query.trim().uppercase(Locale.ROOT)
        return hits.distinctBy{it.symbol}.sortedBy{h->
            when{
                h.symbol.equals(q,true)->0
                h.symbol.startsWith(q,true)->1
                h.name.startsWith(q,true)->2
                h.name.contains(q,true)->3
                else->4
            }
        }.take(LIMIT)
    }
    fun local(assets:List<Asset>,query:String,quotes:Map<String,Quote>):List<SearchHit>{
        val q=query.trim()
        if(q.length<2)return emptyList()
        return rank(assets.filter{it.symbol.contains(q,true)||it.name.contains(q,true)}.map{SearchHit(it.symbol,it.name,"",quotes[it.symbol])},q)
    }
    fun newest(a:Quote?,b:Quote?):Quote?=when{
        a==null->b
        b==null->a
        b.time>a.time||b.time==a.time&&b.fetched>=a.fetched->b
        else->a
    }
    fun due(hits:List<SearchHit>,quotes:Map<String,Quote>,now:Long):List<String> =
        hits.map{it.symbol}.distinct().filter{symbol->quotes[symbol]?.let{now-it.fetched !in 0..TTL}?:true}
    fun purchase(asset:Asset,quoteCurrency:String):String{
        val value=asset.cost?:return "Пок. —"
        val suffix=asset.currency.takeIf{it.isNotBlank()&&!it.equals(quoteCurrency,true)}?.let{" $it"}.orEmpty()
        return "Пок. "+Format.money(value)+suffix
    }
}
