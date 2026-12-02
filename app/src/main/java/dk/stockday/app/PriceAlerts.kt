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
        val lines=hits.map{(q,_)->q.symbol+" "+Format.change(q.percent)+" · "+Format.money(q.price)+" "+q.currency}
        val intent=PendingIntent.getActivity(c,901,Intent(c,MainActivity::class.java).putExtra("mode",if(source=="portfolio")"portfolio" else if(source=="watch")"watch" else if(s.assets().any{a->a.list=="portfolio"&&hits.any{it.first.symbol==a.symbol}})"portfolio" else "watch").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val style=NotificationCompat.InboxStyle();lines.take(10).forEach{style.addLine(it)};if(lines.size>10)style.setSummaryText("Всего: "+lines.size)
        val n=NotificationCompat.Builder(c,"price_moves").setSmallIcon(R.drawable.lucide_chart).setContentTitle("StockDay · движение акций").setContentText(lines.first()).setStyle(style).setContentIntent(intent).setAutoCancel(true).setOnlyAlertOnce(true).build()
        nm.notify(901,n);val e=state.edit();hits.forEach{e.putLong(it.second,now)};e.apply()
    }
}
