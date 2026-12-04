package dk.stockday.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Store(context: Context) {
    val prefs=context.applicationContext.getSharedPreferences("stockday",Context.MODE_PRIVATE)
    companion object {
        private val lock=Any()
        private var cachedAssets:Pair<String?,List<Asset>>?=null
        private val cachedQuotes=object:LinkedHashMap<String,Pair<String?,List<Quote>>>(4,0.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<String?,List<Quote>>>?)=size>4
        }
    }
    private fun array(s:String?)=runCatching{JSONArray(s?:"[]")}.getOrDefault(JSONArray())
    private fun JSONObject.num(vararg keys:String):Double?=keys.firstNotNullOfOrNull { k -> if(isNull(k)) null else optDouble(k).takeIf{it.isFinite()} }
    private fun JSONObject.str(vararg keys:String):String=keys.firstNotNullOfOrNull{ k -> if(isNull(k)) null else optString(k).takeIf{it.isNotBlank()} }.orEmpty()
    private fun asset(o:JSONObject, defaultList:String):Asset? {
        val symbol=Core.symbol(o.str("symbol","ticker","code"))?:return null
        return Asset(symbol,o.str("name","company","shortName"),o.str("list","type").takeIf{it.isNotBlank()}?.let(Core::list)?:if(o.has("watch")) { if(o.optBoolean("watch")) "watch" else "portfolio" } else defaultList,o.num("shares","quantity","qty"),o.num("cost","buyPrice","purchasePrice","averagePrice","avgPrice","buy"),o.str("widget","showInWidget").lowercase(java.util.Locale.ROOT) !in setOf("false","no","0"),o.has("widget")||o.has("showInWidget"),o.str("currency","quoteCurrency"))
    }
    fun parseImport(raw:String,defaultList:String):List<Asset>{
        val text=raw.removePrefix("\uFEFF").trim(); if(!text.startsWith("[")&&!text.startsWith("{"))return Core.parseCsv(text,defaultList)
        fun read(arr:JSONArray,kind:String)= (0 until arr.length()).mapNotNull { i -> when(val x=arr.opt(i)){is JSONObject->asset(x,kind);is String->Core.symbol(x)?.let{Asset(it,list=kind,widgetSpecified=false)};else->null} }
        if(text.startsWith("["))return read(JSONArray(text),defaultList)
        val root=JSONObject(text); val out=mutableListOf<Asset>(); for(k in listOf("portfolio","holdings","watchlist","watch","tracking","stocks","assets","items","positions","data")) root.optJSONArray(k)?.let{out+=read(it,when(k){"portfolio","holdings"->"portfolio";"watchlist","watch","tracking"->"watch";else->defaultList})}
        return if(out.isEmpty())listOfNotNull(asset(root,defaultList)) else out
    }
    fun assets():List<Asset> = synchronized(lock){
        val raw=prefs.getString("assets",null)
        cachedAssets?.takeIf{it.first==raw}?.let{return@synchronized it.second}
        val a=array(raw);val items=java.util.Collections.unmodifiableList((0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{o->asset(o,"watch")}})
        cachedAssets=raw to items;items
    }
    private fun saveAssets(a:List<Asset>){val arr=JSONArray();a.forEach{arr.put(JSONObject().put("symbol",it.symbol).put("name",it.name).put("list",it.list).put("shares",it.shares?:JSONObject.NULL).put("cost",it.cost?:JSONObject.NULL).put("widget",it.widget).put("currency",it.currency))};prefs.edit().putString("assets",arr.toString()).apply()}
    fun upsert(a:Asset)=synchronized(lock){saveAssets(Core.merge(assets(),listOf(a)))}
    fun replace(a:Asset)=synchronized(lock){saveAssets(Core.merge(assets().filterNot{it.symbol==a.symbol&&it.list==a.list},listOf(a)))}
    fun remove(a:Asset)=synchronized(lock){saveAssets(assets().filterNot{it.symbol==a.symbol&&it.list==a.list})}
    fun setWidgets(kind:String, enabled:Boolean)=synchronized(lock){saveAssets(assets().map{if(it.list==kind)it.copy(widget=enabled) else it})}
    fun importAssets(a:List<Asset>):Int=synchronized(lock){val old=assets();val merged=Core.merge(old,a);saveAssets(merged);merged.size-old.size}
    private fun json(q:Quote)=JSONObject().put("symbol",q.symbol).put("name",q.name).put("price",q.price).put("previous",q.previous?:JSONObject.NULL).put("currency",q.currency).put("time",q.time).put("fetched",q.fetched).put("history",JSONArray(q.history))
    private fun decode(o:JSONObject):Quote? {val sym=Core.symbol(o.optString("symbol"))?:return null;val price=o.num("price")?:return null;val h=o.optJSONArray("history")?:JSONArray();return Quote(sym,o.optString("name"),price,o.num("previous"),o.optString("currency"),o.optLong("time"),o.optLong("fetched"),(0 until h.length()).mapNotNull{h.optDouble(it).takeIf(Double::isFinite)})}
    fun quotes(key:String="quotes"):List<Quote> = synchronized(lock){
        val raw=prefs.getString(key,null)
        cachedQuotes[key]?.takeIf{it.first==raw}?.let{return@synchronized it.second}
        val a=array(raw);val items=java.util.Collections.unmodifiableList((0 until a.length()).mapNotNull{a.optJSONObject(it)?.let(::decode)})
        cachedQuotes[key]=raw to items;items
    }
    fun saveQuotes(q:List<Quote>,key:String="quotes",merge:Boolean=true)=synchronized(lock){val items=if(merge)(quotes(key)+q).associateBy{it.symbol}.values else q;val arr=JSONArray();items.forEach{arr.put(json(it))};prefs.edit().putString(key,arr.toString()).apply()}
    fun commitRefresh(q:List<Quote>,leaders:Map<String,List<Quote>>,message:String,success:Boolean,complete:Boolean,calls:Int)=synchronized(lock){
        val e=prefs.edit();val now=System.currentTimeMillis()
        fun write(key:String,items:Collection<Quote>){val a=JSONArray();items.forEach{a.put(json(it))};val raw=a.toString();e.putString(key,raw);cachedQuotes[key]=raw to java.util.Collections.unmodifiableList(items.toList())}
        if(q.isNotEmpty())write("quotes",(quotes()+q).associateBy{it.symbol}.values)
        leaders.forEach{(key,items)->write(key,items)}
        e.putLong("attempt",now).putString("status",message).putInt("last_refresh_requests",calls)
        if(success)e.putLong("updated",now);if(complete)e.putLong("complete",now)
        e.apply()
    }
    fun setStatus(message:String,success:Boolean,complete:Boolean=success)=synchronized(lock){val e=prefs.edit().putLong("attempt",System.currentTimeMillis()).putString("status",message);if(success)e.putLong("updated",System.currentTimeMillis());if(complete)e.putLong("complete",System.currentTimeMillis());e.apply()}
}
