package dk.stockday.app

import org.json.JSONObject
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset

data class CompanyNews(val title:String,val publisher:String,val url:String,val published:Long)
data class CompanyResearch(val at:Long,val measures:Map<String,Double>,val priceCurrency:String,val financialCurrency:String,
                           val earnings:List<String>,val news:List<CompanyNews>,val warnings:List<String>)
internal object ResearchParser {
    private val measures=listOf("targetMeanPrice","targetLowPrice","targetHighPrice","numberOfAnalystOpinions","revenueGrowth",
        "earningsGrowth","totalRevenue","totalDebt","totalCash","freeCashflow","debtToEquity","profitMargins")
    private fun number(value:Any?):Double?=when(value){
        is Number->value.toDouble()
        is JSONObject->value.optDouble("raw")
        else->null
    }?.takeIf{it.isFinite()}
    fun parse(symbol:String,summary:JSONObject?,news:JSONObject?,now:Long):CompanyResearch {
        val warnings=mutableListOf<String>()
        val item=summary?.optJSONObject("quoteSummary")?.optJSONArray("result")?.optJSONObject(0)
        val data=item?.optJSONObject("financialData")
        val numbers=measures.mapNotNull{k->number(data?.opt(k))?.let{k to it}}.toMap()
        if(numbers.isEmpty())warnings.add("Финансовые показатели не получены от источника")
        val upcoming=item?.optJSONObject("calendarEvents")?.optJSONObject("earnings")?.optJSONArray("earningsDate")
        val currentDay=Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
        val days=(0 until minOf(upcoming?.length()?:0,8)).mapNotNull{i->
            val seconds=number(upcoming?.opt(i))?.toLong()?.takeIf{it in 1..4_102_444_800L}?:return@mapNotNull null
            Instant.ofEpochSecond(seconds).atZone(ZoneOffset.UTC).toLocalDate().takeIf{!it.isBefore(currentDay)}?.toString()
        }.distinct().sorted()
        val items=news?.optJSONArray("news")
        val matched=(0 until minOf(items?.length()?:0,30)).mapNotNull{i->
            val n=items?.optJSONObject(i)?:return@mapNotNull null
            val tickers=n.optJSONArray("relatedTickers")?:return@mapNotNull null
            if((0 until tickers.length()).none{tickers.optString(it).equals(symbol,true)})return@mapNotNull null
            val title=n.optString("title").trim().take(240).takeIf{it.isNotBlank()}?:return@mapNotNull null
            val time=n.optLong("providerPublishTime")
            if(time !in 1..(now/1000+300))return@mapNotNull null
            val url=runCatching{URI(n.optString("link").take(2048))}.getOrNull()
                ?.takeIf{it.scheme=="https"&&it.host!=null&&it.userInfo==null}?:return@mapNotNull null
            CompanyNews(title,n.optString("publisher").trim().take(80),url.toString(),time*1000)
        }.distinctBy{it.url}.sortedByDescending{it.published}.take(8)
        if(items==null)warnings.add("Новости не получены от источника")
        return CompanyResearch(now,numbers,item?.optJSONObject("price")?.optString("currency").orEmpty(),
            data?.optString("financialCurrency").orEmpty(),days,matched,warnings)
    }
}
