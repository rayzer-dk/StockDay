package dk.stockday.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class RateLimitException:java.io.IOException("HTTP 429")
class BatchUnavailable:java.io.IOException("Пакетный источник недоступен")
object Market {
    private val session=java.net.CookieManager(null,java.net.CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var crumb:String?=null
    private var sessionAt=0L
    private val batchLock=Any()
    private fun sessionGet(url:String):Pair<Int,String>{
        val uri=java.net.URI(url)
        val c=URL(url).openConnection() as HttpURLConnection
        try{
            c.connectTimeout=5000;c.readTimeout=7000;c.instanceFollowRedirects=false
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Android) StockDay/0.2.7")
            c.setRequestProperty("Accept","application/json, text/plain, */*")
            session.get(uri,emptyMap()).forEach{(k,v)->c.setRequestProperty(k,v.joinToString("; "))}
            val code=c.responseCode
            session.put(uri,c.headerFields.filterKeys{it!=null})
            if(code==429)throw RateLimitException()
            val body=(if(code in 200..299)c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use{it.readText()}.orEmpty()
            return code to body
        }finally{c.disconnect()}
    }
    private fun ensureSession():String{
        val now=System.currentTimeMillis()
        if(crumb!=null&&now-sessionAt<3_600_000L)return crumb!!
        session.cookieStore.removeAll();sessionGet("https://fc.yahoo.com/")
        val (code,token)=sessionGet("https://query1.finance.yahoo.com/v1/test/getcrumb")
        if(code!=200||token.isBlank()||token.length>128||token.any{it.isWhitespace()}||token.contains("<"))throw BatchUnavailable()
        crumb=token;sessionAt=now;return token
    }
    fun batch(symbols:List<String>,cached:Map<String,Quote>):List<Quote> = synchronized(batchLock){
        val valid=symbols.mapNotNull(Core::symbol).distinct().take(50)
        if(valid.isEmpty())return@synchronized emptyList()
        val path="https://query1.finance.yahoo.com/v7/finance/quote?symbols="+enc(valid.joinToString(","))+"&formatted=false"
        var response=sessionGet(path+(crumb?.let{"&crumb="+enc(it)}?:""))
        if(response.first==401||response.first==403){crumb=null;response=sessionGet(path+"&crumb="+enc(ensureSession()))}
        if(response.first!=200)throw BatchUnavailable()
        val arr=JSONObject(response.second).optJSONObject("quoteResponse")?.optJSONArray("result")?:throw BatchUnavailable()
        val now=System.currentTimeMillis()
        val out=(0 until arr.length()).mapNotNull{i->
            val o=arr.optJSONObject(i)?:return@mapNotNull null
            val symbol=Core.symbol(o.optString("symbol"))?.takeIf{it in valid}?:return@mapNotNull null
            val price=o.num("regularMarketPrice")?:return@mapNotNull null
            val time=o.optLong("regularMarketTime")*1000
            if(price<0||time<=0)return@mapNotNull null
            val prior=cached[symbol];if(prior!=null&&prior.time>time)return@mapNotNull null
            Quote(symbol,o.optString("longName",o.optString("shortName",prior?.name?:symbol)),price,o.num("regularMarketPreviousClose")?:o.num("regularMarketChange")?.let{price-it},o.optString("currency",prior?.currency.orEmpty()),time,now,prior?.history.orEmpty())
        }.distinctBy{it.symbol}
        if(out.isEmpty())throw BatchUnavailable()
        out
    }
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun get(path:String):JSONObject {
        var error:Exception?=null
        for(host in listOf("query1.finance.yahoo.com","query2.finance.yahoo.com")) {
            val c=URL("https://$host$path").openConnection() as HttpURLConnection
            try {c.connectTimeout=6000;c.readTimeout=8000;c.instanceFollowRedirects=false;c.setRequestProperty("User-Agent","Mozilla/5.0 (Android) StockDay/0.2.7");c.setRequestProperty("Accept","application/json");val code=c.responseCode;if(code!=200)throw java.io.IOException("HTTP $code");return JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use{it.readText()})}catch(e:Exception){error=e;if(e.message=="HTTP 429")throw RateLimitException()}finally{c.disconnect()}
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
    private data class HistoryCacheEntry(val stored:Long,val value:PriceHistory)
    private val historyCache=object:LinkedHashMap<Pair<String,HistoryPeriod>,HistoryCacheEntry>(48,0.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<String,HistoryPeriod>,HistoryCacheEntry>?)=size>48
    }
    fun history(symbol:String,period:HistoryPeriod):PriceHistory {
        val ticker=Core.symbol(symbol)?:error("Тикер")
        val key=ticker to period
        val now=android.os.SystemClock.elapsedRealtime()
        synchronized(historyCache){historyCache[key]?.takeIf{now-it.stored<period.ttlMs}?.let{return it.value}}
        val obj=get("/v8/finance/chart/${enc(ticker)}?range=${period.range}&interval=${period.interval}").getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val meta=obj.getJSONObject("meta")
        val times=obj.optJSONArray("timestamp")?:error("История недоступна")
        val closes=obj.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")?:error("История недоступна")
        val points=HistoryPolicy.points((0 until times.length()).map{times.optLong(it)},(0 until closes.length()).map{closes.optDouble(it).takeIf(Double::isFinite)})
        if(points.isEmpty())error("История недоступна")
        val value=PriceHistory(period,meta.optString("currency"),meta.optString("exchangeTimezoneName","UTC"),points)
        synchronized(historyCache){historyCache[key]=HistoryCacheEntry(android.os.SystemClock.elapsedRealtime(),value)}
        return value
    }
    private val searchCache=object:LinkedHashMap<String,Quote>(64,0.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Quote>?)=size>128
    }
    @Volatile private var searchBatchRetryAt=0L
    @Volatile private var searchRateLimitUntil=0L
    fun search(query:String):List<SearchHit>{
        val a=get("/v1/finance/search?q=${enc(query.take(80))}&quotesCount=15&newsCount=0&enableFuzzyQuery=true").getJSONArray("quotes")
        val hits=(0 until a.length()).mapNotNull{i->
            val o=a.optJSONObject(i)?:return@mapNotNull null
            if(o.optString("quoteType")!="EQUITY")return@mapNotNull null
            val sym=Core.symbol(o.optString("symbol"))?:return@mapNotNull null
            val name=o.optString("longname",o.optString("shortname",sym))
            val price=o.num("regularMarketPrice")
            val time=o.optLong("regularMarketTime")*1000
            val currency=o.optString("currency")
            val quote=if(price!=null&&price>=0&&time>0&&currency.isNotBlank())Quote(sym,name,price,o.num("regularMarketPreviousClose")?:o.num("regularMarketChange")?.let{price-it},currency,time,System.currentTimeMillis()) else null
            SearchHit(sym,name,o.optString("exchDisp",o.optString("exchange")),quote)
        }
        return SearchPolicy.rank(hits,query)
    }
    fun searchQuotes(hits:List<SearchHit>,saved:Map<String,Quote>,onQuote:(Quote)->Unit){
        val now=System.currentTimeMillis()
        val known=linkedMapOf<String,Quote>()
        hits.forEach{hit->
            val cached=synchronized(searchCache){searchCache[hit.symbol]}
            SearchPolicy.newest(SearchPolicy.newest(saved[hit.symbol],cached),hit.quote)?.let{known[hit.symbol]=it}
        }
        known.values.forEach(onQuote)
        fun receive(q:Quote){
            known[q.symbol]=SearchPolicy.newest(known[q.symbol],q)?:q
            synchronized(searchCache){searchCache[q.symbol]=known.getValue(q.symbol)}
            onQuote(known.getValue(q.symbol))
        }
        if(Thread.currentThread().isInterrupted||now<searchRateLimitUntil)return
        val due=SearchPolicy.due(hits,known,now)
        if(due.isEmpty())return
        if(now>=searchBatchRetryAt){
            try{batch(due,known).forEach(::receive)}
            catch(_:RateLimitException){searchRateLimitUntil=now+120_000L;return}
            catch(_:Exception){searchBatchRetryAt=now+600_000L}
        }
        // Never start an unbounded per-result request loop on search.
        val start=android.os.SystemClock.elapsedRealtime()
        for(symbol in SearchPolicy.due(hits,known,System.currentTimeMillis()).take(SearchPolicy.FALLBACK_LIMIT)){
            if(Thread.currentThread().isInterrupted||android.os.SystemClock.elapsedRealtime()-start>12_000L)break
            try{receive(quote(symbol))}
            catch(_:RateLimitException){searchRateLimitUntil=System.currentTimeMillis()+120_000L;break}
            catch(_:Exception){}
        }
    }
    fun cachedDailyHistory(symbol:String):PriceHistory?=synchronized(historyCache){
        val now=android.os.SystemClock.elapsedRealtime()
        historyCache[symbol to HistoryPeriod.YEAR]?.takeIf{now-it.stored<86_400_000L}?.value
    }
    private val researchLock=Any()
    private val reports=object:LinkedHashMap<String,CompanyResearch>(24,0.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,CompanyResearch>?)=size>24
    }
    @Volatile private var researchRateUntil=0L
    private val researchGate=java.util.concurrent.Semaphore(1)
    fun research(symbol:String):CompanyResearch {
        if(!researchGate.tryAcquire())throw IllegalStateException("Данные компании уже загружаются")
        try{return loadResearch(symbol)}finally{researchGate.release()}
    }
    private fun loadResearch(symbol:String):CompanyResearch {
        val ticker=Core.symbol(symbol)?:error("Некорректный тикер")
        val now=System.currentTimeMillis()
        synchronized(researchLock){reports[ticker]?.takeIf{now-it.at<(if(it.warnings.isEmpty())3_600_000L else 300_000L)}?.let{return it}}
        if(now<researchRateUntil)throw RateLimitException()
        fun request(path:String):JSONObject?{
            if(Thread.currentThread().isInterrupted||System.currentTimeMillis()<researchRateUntil)return null
            return try{get(path)}catch(_:RateLimitException){researchRateUntil=System.currentTimeMillis()+300_000L;null}catch(_:Exception){null}
        }
        val news=request("/v1/finance/search?q=${enc(ticker)}&quotesCount=0&newsCount=8")
        val summary=request("/v10/finance/quoteSummary/${enc(ticker)}?modules=financialData,calendarEvents,price&formatted=false")
        val parsed=ResearchParser.parse(ticker,summary,news,now)
        synchronized(researchLock){reports[ticker]=parsed}
        return parsed
    }
    fun leaders(gainers:Boolean):List<Quote>{
        val id=if(gainers)"day_gainers" else "day_losers"
        val a=get("/v1/finance/screener/predefined/saved?scrIds=$id&count=10&formatted=false").getJSONObject("finance").getJSONArray("result").getJSONObject(0).getJSONArray("quotes")
        return (0 until a.length()).mapNotNull{i->val o=a.optJSONObject(i)?:return@mapNotNull null;val s=Core.symbol(o.optString("symbol"))?:return@mapNotNull null;val p=o.num("regularMarketPrice")?:return@mapNotNull null;val prev=o.num("regularMarketPreviousClose")?:o.num("regularMarketChange")?.let{p-it};Quote(s,o.optString("longName",o.optString("shortName",s)),p,prev,o.optString("currency"),o.optLong("regularMarketTime")*1000,System.currentTimeMillis())}.filter{it.percent!=null}.sortedBy{if(gainers) -(it.percent?:0.0) else it.percent?:0.0}.take(10)
    }
}
