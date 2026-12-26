package dk.stockday.app

import java.util.Locale

data class Asset(val symbol: String, val name: String = "", val list: String = "watch", val shares: Double? = null, val cost: Double? = null, val widget: Boolean = true, val widgetSpecified: Boolean = true, val currency: String = "")
data class Quote(val symbol: String, val name: String, val price: Double, val previous: Double?, val currency: String, val time: Long, val fetched: Long, val history: List<Double> = emptyList()) {
    val percent: Double? get() = previous?.takeIf { it.isFinite() && it > 0 }?.let { (price / it - 1) * 100 }?.takeIf { it.isFinite() }
}
object Core {
    private val tickerPattern=Regex("[A-Z0-9^][A-Z0-9.^=_-]{0,29}")
    fun symbol(s: String) = s.trim().uppercase(Locale.ROOT).takeIf { it.matches(tickerPattern) }
    fun list(s: String) = if (s.trim().lowercase(Locale.ROOT) in setOf("portfolio", "holding", "holdings", "портфель")) "portfolio" else "watch"
    fun number(s: String?) = s?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    fun merge(old: List<Asset>, incoming: List<Asset>): List<Asset> {
        val out = linkedMapOf<Pair<String,String>,Asset>()
        for (a in old + incoming) {
            val ticker = symbol(a.symbol) ?: continue
            val kind = list(a.list)
            val normalized = a.copy(symbol=ticker, list=kind, shares=a.shares?.takeIf { it.isFinite() && it >= 0 }, cost=a.cost?.takeIf { it.isFinite() && it >= 0 })
            val key = ticker to kind
            val existing = out[key]
            out[key] = if (existing == null) normalized.copy(widgetSpecified=true) else normalized.copy(name=normalized.name.ifBlank { existing.name }, shares=normalized.shares ?: existing.shares, cost=normalized.cost ?: existing.cost, widget=if(normalized.widgetSpecified) normalized.widget else existing.widget, widgetSpecified=true, currency=normalized.currency.ifBlank { existing.currency })
        }
        return out.values.toList()
    }
    fun stale(fetched:Long, now:Long, intervalMinutes:Long):Boolean = fetched <= 0L || fetched > now || now - fetched > intervalMinutes.coerceIn(15,1440) * 120_000L
    fun refreshStatus(success:Int, failed:Int, stopped:Boolean):String = when {
        stopped -> "Обновление прервано"
        failed>0 && success>0 -> "Часть данных недоступна ($failed)"
        failed>0 -> "Источник недоступен"
        success>0 -> "Обновлено"
        else -> "Нет акций"
    }
    fun pnl(asset: Asset, quote: Quote): Double? = if(asset.currency.isNotBlank() && !asset.currency.equals(quote.currency,true)) null else asset.shares?.takeIf { it.isFinite() && it >= 0 }?.let { n -> asset.cost?.takeIf { it.isFinite() && it >= 0 }?.let { c -> (quote.price-c)*n } }?.takeIf { it.isFinite() }
    fun csvRows(input: String): List<List<String>> {
        val text=input.removePrefix("\uFEFF")
        // Inspect only the first nonblank logical record, ignoring quoted punctuation.
        // A company name may contain more semicolons than the actual delimiter.
        var commas=0;var semicolons=0;var inQuotes=false
        val probe=text.trimStart()
        var j=0
        while(j<probe.length){
            val c=probe[j++]
            if(c=='"'&&inQuotes&&j<probe.length&&probe[j]=='"'){j++;continue}
            if(c=='"'){inQuotes=!inQuotes;continue}
            if(inQuotes)continue
            if(c=='\n'||c=='\r')break
            if(c==',')commas++ else if(c==';')semicolons++
        }
        val sep=if(semicolons>commas) ';' else ','
        val rows=mutableListOf<List<String>>(); var row=mutableListOf<String>(); val cell=StringBuilder(); var quoted=false; var i=0
        while(i<text.length){ val c=text[i++]
            when {
                c=='"' && quoted && i<text.length && text[i]=='"' -> {cell.append('"');i++}
                c=='"' -> quoted=!quoted
                c==sep && !quoted -> {row.add(cell.toString());cell.clear()}
                (c=='\n'||c=='\r') && !quoted -> {if(c=='\r'&&i<text.length&&text[i]=='\n')i++;row.add(cell.toString());cell.clear();if(row.any { it.isNotBlank() }) rows.add(row);row=mutableListOf()}
                else -> cell.append(c)
            }
        }
        require(!quoted) { "Незакрытые кавычки CSV" }
        row.add(cell.toString());if(row.any { it.isNotBlank() }) rows.add(row);return rows
    }
    fun parseCsv(input:String, defaultList:String):List<Asset>{
        val rows=csvRows(input);if(rows.isEmpty())return emptyList();val header=rows.first().map{it.trim().lowercase(Locale.ROOT)}
        val hasHeader=header.any{it in setOf("symbol","ticker","тикер","code")}
        return (if(hasHeader) rows.drop(1) else rows).mapNotNull{row ->
            fun get(vararg names:String):String? = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it>=0 }?.let { row.getOrNull(it) } }
            val sym=symbol((if(hasHeader)get("symbol","ticker","тикер","code") else row.firstOrNull()).orEmpty())?:return@mapNotNull null
            Asset(sym,if(hasHeader)get("name","company","название").orEmpty() else row.getOrNull(1).orEmpty(),if(hasHeader)get("list","type")?.takeIf{it.isNotBlank()}?.let(::list)?:defaultList else defaultList,if(hasHeader)number(get("shares","quantity","qty","количество")) else null,if(hasHeader)number(get("cost","buyprice","purchaseprice","averageprice","avgprice","buy","цена")) else null, get("widget","showinwidget")?.trim()?.lowercase(Locale.ROOT) !in setOf("false","0","no"), !get("widget","showinwidget").isNullOrBlank(),get("currency","валюта").orEmpty())
        }
    }
    fun exportCsv(assets:List<Asset>):String {
        fun field(s:String):String="\""+s.replace("\"","\"\"")+"\""
        return "symbol,name,list,shares,cost,widget,currency\n"+assets.joinToString("\n"){a->listOf(a.symbol,a.name,a.list,a.shares?.toString().orEmpty(),a.cost?.toString().orEmpty(),a.widget.toString(),a.currency).joinToString(","){field(it)}}+"\n"
    }
}
