package dk.stockday.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class SearchHit(val symbol:String,val name:String,val exchange:String)
class RateLimitException:java.io.IOException("HTTP 429")
object Market {
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun get(path:String):JSONObject {
        var error:Exception?=null
        for(host in listOf("query1.finance.yahoo.com","query2.finance.yahoo.com")) {
            val c=URL("https://$host$path").openConnection() as HttpURLConnection
            try {c.connectTimeout=6000;c.readTimeout=8000;c.instanceFollowRedirects=false;c.setRequestProperty("User-Agent","Mozilla/5.0 (Android) StockDay/0.1.3");c.setRequestProperty("Accept","application/json");val code=c.responseCode;if(code!=200)throw java.io.IOException("HTTP $code");return JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use{it.readText()})}catch(e:Exception){error=e;if(e.message=="HTTP 429")throw RateLimitException()}finally{c.disconnect()}
        };throw error?:java.io.IOException("Нет данных")
    }
    private fun JSONObject.num(k:String)=optDouble(k).takeIf{it.isFinite()}
    fun quote(symbol:String):Quote {
        val s=Core.symbol(symbol)?:error("Тикер")
        val obj=get("/v8/finance/chart/${enc(s)}?range=1mo&interval=1d").getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val m=obj.getJSONObject("meta");val p=m.num("regularMarketPrice")?:error("Цена отсутствует")
        val closes=obj.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
        val times=obj.optJSONArray("timestamp");val t=m.optLong("regularMarketTime")
        val history=if(closes==null) emptyList() else (0 until closes.length()).mapNotNull{closes.optDouble(it).takeIf(Double::isFinite)}
        // Daily candles' timestamps mark the opening of each session. Exclude current market session.
        val zone=runCatching{java.time.ZoneId.of(m.optString("exchangeTimezoneName","UTC"))}.getOrDefault(java.time.ZoneOffset.UTC)
        fun day(sec:Long)=java.time.Instant.ofEpochSecond(sec).atZone(zone).toLocalDate()
        val prev=if(closes!=null&&times!=null&&t>0)(minOf(closes.length(),times.length())-1 downTo 0).firstNotNullOfOrNull{i->if(day(times.optLong(i))<day(t))closes.optDouble(i).takeIf(Double::isFinite) else null} else null
        return Quote(s,m.optString("longName",m.optString("shortName",s)),p,m.num("regularMarketPreviousClose")?:prev,m.optString("currency"),t*1000,System.currentTimeMillis(),history)
    }
    fun search(query:String):List<SearchHit>{
        val a=get("/v1/finance/search?q=${enc(query.take(80))}&quotesCount=12&newsCount=0&enableFuzzyQuery=true").getJSONArray("quotes")
        return (0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;if(o.optString("quoteType")!="EQUITY")return@mapNotNull null;val sym=Core.symbol(o.optString("symbol"))?:return@mapNotNull null;SearchHit(sym,o.optString("longname",o.optString("shortname",sym)),o.optString("exchDisp",o.optString("exchange")))}.distinctBy{it.symbol}
    }
    fun leaders(gainers:Boolean):List<Quote>{
        val id=if(gainers)"day_gainers" else "day_losers"
        val a=get("/v1/finance/screener/predefined/saved?scrIds=$id&count=10&formatted=false").getJSONObject("finance").getJSONArray("result").getJSONObject(0).getJSONArray("quotes")
        return (0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;val s=Core.symbol(o.optString("symbol"))?:return@mapNotNull null;val p=o.num("regularMarketPrice")?:return@mapNotNull null;val prev=o.num("regularMarketPreviousClose")?:o.num("regularMarketChange")?.let{p-it};Quote(s,o.optString("longName",o.optString("shortName",s)),p,prev,o.optString("currency"),o.optLong("regularMarketTime")*1000,System.currentTimeMillis())}.filter{it.percent!=null}.sortedBy{if(gainers) -(it.percent?:0.0) else it.percent?:0.0}.take(10)
    }
}
