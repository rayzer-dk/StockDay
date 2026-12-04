package dk.stockday.app
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlin.math.abs
object AlertPolicy {
    fun scope(value:String?):String=if(value in setOf("portfolio","watch","all")) value!! else "watch"
    fun symbols(assets:List<Asset>,scope:String):Set<String> = assets.filter{scope=="all"||it.list==scope}.map{it.symbol}.toSet()
    fun direction(percent:Double?,threshold:Int):Int=when{percent==null||!percent.isFinite()->0;percent>=threshold->1;percent<=-threshold->-1;else->0}
    fun eligible(q:Quote,now:Long):Boolean=q.time>0&&now-q.time in 0..86_400_000L
}
object PriceAlerts {
    fun publish(c:Context,s:Store,quotes:List<Quote>){
        if(!s.prefs.getBoolean("alerts",false))return
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val nm=c.getSystemService(NotificationManager::class.java)
        if(!nm.areNotificationsEnabled())return
        nm.createNotificationChannel(NotificationChannel("price_moves","Изменение стоимости акций",NotificationManager.IMPORTANCE_DEFAULT))
        val source=AlertPolicy.scope(s.prefs.getString("alert_scope","watch"))
        val watch=AlertPolicy.symbols(s.assets(),source)
        val threshold=s.prefs.getInt("alert_threshold",10).coerceIn(1,100)
        val now=System.currentTimeMillis()
        val state=c.getSharedPreferences("price_alert_state",Context.MODE_PRIVATE)
        val hits=quotes.distinctBy{it.symbol}.filter{it.symbol in watch&&AlertPolicy.eligible(it,now)}.mapNotNull{q->
            val direction=AlertPolicy.direction(q.percent,threshold)
            val key=q.symbol+"_"+direction
            if(direction==0||now-state.getLong(key,0L)<86_400_000L)null else q to key
        }
        if(hits.isEmpty())return
        val assets=s.assets()
        val editor=state.edit()
        val grouped=hits.size>1
        val group="stockday-price-moves"
        val entries=hits.take(10)
        fun intent(q:Quote):PendingIntent {
            val mode=if(source=="portfolio"||source=="watch")source else if(assets.any{it.symbol==q.symbol&&it.list=="portfolio"})"portfolio" else "watch"
            val uri=android.net.Uri.Builder().scheme("stockday").authority("price-move").appendPath(q.symbol).build()
            return PendingIntent.getActivity(c,q.symbol.hashCode(),Intent(c,MainActivity::class.java).setData(uri)
                .putExtra("mode",mode).putExtra("symbol",q.symbol).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        fun line(q:Quote)=q.symbol+" "+Format.change(q.percent)+" · "+Format.money(q.price)+" "+q.currency
        for((q,_) in entries){
            val n=NotificationCompat.Builder(c,"price_moves").setSmallIcon(R.drawable.lucide_chart)
                .setContentTitle(q.symbol+" · движение цены").setContentText(line(q))
                .setContentIntent(intent(q)).setAutoCancel(true).setOnlyAlertOnce(true)
            if(grouped)n.setGroup(group).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            nm.notify("move:"+q.symbol,901,n.build())
        }
        if(grouped){
            val style=NotificationCompat.InboxStyle()
            entries.forEach{style.addLine(line(it.first))}
            if(hits.size>entries.size)style.setSummaryText("Всего: "+hits.size)
            val first=entries.first().first
            val summary=NotificationCompat.Builder(c,"price_moves").setSmallIcon(R.drawable.lucide_chart)
                .setContentTitle("StockDay · движение акций").setContentText(line(first)).setStyle(style)
                .setContentIntent(intent(first)).setGroup(group).setGroupSummary(true).setOnlyAlertOnce(true).setAutoCancel(true)
            nm.notify("move:summary",901,summary.build())
        }
        hits.forEach{editor.putLong(it.second,now)};editor.apply()
    }
}
