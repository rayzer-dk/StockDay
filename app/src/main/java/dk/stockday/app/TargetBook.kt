package dk.stockday.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class TargetHit(val symbol:String,val currency:String,val price:Double,val level:Double,val at:Long,val direction:Int)
class TargetBook(c:Context) {
    private val prefs=c.applicationContext.getSharedPreferences("stockday_price_targets",Context.MODE_PRIVATE)
    companion object {private val lock=Any();private const val LIMIT=300;private const val HISTORY=100}
    private fun decode(raw:String?):JSONObject=runCatching{JSONObject(raw?:"{}")}.getOrDefault(JSONObject())
    private fun validNumber(n:Double)=n.takeIf{it.isFinite()&&it>0}
    private fun parse(symbol:String,o:JSONObject):PriceTarget?{
        val level=validNumber(o.optDouble("level"))?:return null
        return PriceTarget(symbol,level,validNumber(o.optDouble("baseline")),o.optString("currency"),o.optLong("setAt"),o.optLong("lastQuoteAt"),o.optBoolean("reached"))
    }
    private fun encode(t:PriceTarget)=JSONObject().put("level",t.level).put("baseline",t.baseline?:JSONObject.NULL).put("currency",t.currency).put("setAt",t.setAt).put("lastQuoteAt",t.lastQuoteAt).put("reached",t.reached)
    private fun targets():JSONObject=decode(prefs.getString("targets",null))
    fun all():List<PriceTarget> = synchronized(lock){
        val o=targets();o.keys().asSequence().mapNotNull{key->o.optJSONObject(key)?.let{parse(key,it)}}.sortedByDescending{it.setAt}.toList()
    }
    internal fun markers():Map<String,TargetMarker> = synchronized(lock){
        val o=targets()
        o.keys().asSequence().mapNotNull{key->o.optJSONObject(key)?.let{parse(key,it)}?.let{key to TargetMarker.from(it)}}.toMap()
    }
    internal fun register(listener:android.content.SharedPreferences.OnSharedPreferenceChangeListener)=prefs.registerOnSharedPreferenceChangeListener(listener)
    internal fun unregister(listener:android.content.SharedPreferences.OnSharedPreferenceChangeListener)=prefs.unregisterOnSharedPreferenceChangeListener(listener)
    fun find(symbol:String):PriceTarget?=synchronized(lock){targets().optJSONObject(symbol)?.let{parse(symbol,it)}}
    fun set(symbol:String,level:Double?,reference:Quote?,now:Long=System.currentTimeMillis()):Boolean=synchronized(lock){
        val obj=targets()
        if(Core.symbol(symbol)!=symbol)return@synchronized false
        if(level==null){obj.remove(symbol)}else{
            if(obj.length()>=LIMIT&&!obj.has(symbol))return@synchronized false
            val old=obj.optJSONObject(symbol)?.let{parse(symbol,it)}
            if(old?.level==level)return@synchronized true
            obj.put(symbol,encode(TargetRules.create(symbol,level,reference,now)))
        }
        prefs.edit().putString("targets",obj.toString()).apply()
        true
    }
    fun importWindows(raw:String,now:Long=System.currentTimeMillis()):Int=synchronized(lock){
        val rows=decode(raw.removePrefix("\uFEFF")).optJSONArray("positions")?:return@synchronized 0
        val obj=targets();var count=0
        for(i in 0 until rows.length()){
            if(obj.length()>=LIMIT)break
            val p=rows.optJSONObject(i)?:continue
            val symbol=Core.symbol(p.optString("symbol"))?:continue
            if(obj.has(symbol))continue
            val price=validNumber(p.optDouble("target"))?:continue
            val currency=p.optString("currency").takeIf{it.matches(Regex("[A-Za-z]{3}"))}.orEmpty()
            val oldTime=runCatching{Instant.parse(p.optString("targetSetAt")).toEpochMilli()}.getOrNull()?.takeIf{it in 1..now}
            val base=validNumber(p.optDouble("targetBase"))?.takeIf{it!=price&&oldTime!=null&&currency.isNotBlank()}
            obj.put(symbol,encode(PriceTarget(symbol,price,base,currency,now)))
            count++
        }
        if(count>0)prefs.edit().putString("targets",obj.toString()).apply()
        count
    }
    private fun historyJson()=runCatching{JSONArray(prefs.getString("history","[]"))}.getOrDefault(JSONArray())
    private fun encode(h:TargetHit)=JSONObject().put("symbol",h.symbol).put("currency",h.currency).put("price",h.price).put("level",h.level).put("at",h.at).put("direction",h.direction)
    fun history():List<TargetHit> = synchronized(lock){
        val arr=historyJson()
        (0 until arr.length()).mapNotNull{i->arr.optJSONObject(i)?.let{o->TargetHit(o.optString("symbol"),o.optString("currency"),o.optDouble("price"),o.optDouble("level"),o.optLong("at"),o.optInt("direction"))}}
    }
    fun observe(quotes:List<Quote>,now:Long=System.currentTimeMillis()):List<TargetHit> = synchronized(lock){
        val obj=targets()
        if(obj.length()==0)return@synchronized emptyList()
        val hits=ArrayList<TargetHit>();var updated=false
        for(q in quotes){
            val old=obj.optJSONObject(q.symbol)?.let{parse(q.symbol,it)}?:continue
            val result=TargetRules.observe(old,q,now)
            if(result.state!=old){obj.put(q.symbol,encode(result.state));updated=true}
            if(result.alert)hits.add(TargetHit(q.symbol,q.currency,q.price,old.level,q.time,old.direction))
        }
        if(updated){
            val editor=prefs.edit().putString("targets",obj.toString())
            if(hits.isNotEmpty()){
                val old=historyJson();val list=JSONArray()
                hits.sortedByDescending{it.at}.take(HISTORY).forEach{list.put(encode(it))}
                for(i in 0 until minOf(old.length(),HISTORY-list.length()))list.put(old.optJSONObject(i))
                editor.putString("history",list.toString())
            }
            editor.apply()
        }
        hits
    }
}
object TargetNotifier{
    fun show(c:Context,hits:List<TargetHit>){
        if(hits.isEmpty()||Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val nm=c.getSystemService(NotificationManager::class.java)
        if(!nm.areNotificationsEnabled())return
        nm.createNotificationChannel(NotificationChannel("personal_price_targets","Личные ценовые цели",NotificationManager.IMPORTANCE_DEFAULT))
        for(h in hits.take(12)){
            val intent=Intent(c,MainActivity::class.java).setData(Uri.Builder().scheme("stockday").authority("price-target").appendPath(h.symbol).build())
                .putExtra("mode","watch").putExtra("symbol",h.symbol).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val action=PendingIntent.getActivity(c,h.symbol.hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val arrow=if(h.direction<0)"↓" else "↑"
            val text="$arrow ${Format.money(h.price)} ${h.currency} · цель ${Format.money(h.level)}"
            nm.notify("target:"+h.symbol,17,NotificationCompat.Builder(c,"personal_price_targets")
                .setSmallIcon(R.drawable.lucide_chart).setContentTitle("${h.symbol} · цена достигнута")
                .setContentText(text).setContentIntent(action).setAutoCancel(true).setOnlyAlertOnce(true).build())
        }
    }
}
