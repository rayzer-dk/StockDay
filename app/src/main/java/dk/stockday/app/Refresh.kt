package dk.stockday.app

import android.app.Application
import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class StockApplication:Application(){override fun onCreate(){super.onCreate();Refresh.schedule(this)}}
object Refresh {
    private val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun schedule(c:Context,force:Boolean=false){val s=Store(c);val wm=WorkManager.getInstance(c)
        if(!s.prefs.getBoolean("auto",true)){wm.cancelUniqueWork("periodic-quotes");return}
        val minutes=s.prefs.getLong("interval",15).coerceIn(15,1440)
        val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(s.prefs.getBoolean("economy",true)).build();val req=PeriodicWorkRequestBuilder<QuoteWorker>(minutes,TimeUnit.MINUTES).setInitialDelay(minutes,TimeUnit.MINUTES).setConstraints(constraints).build()
        wm.enqueueUniquePeriodicWork("periodic-quotes",if(force)ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,req)
    }
    fun now(c:Context){WorkManager.getInstance(c).enqueueUniqueWork("manual-quotes",ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<QuoteWorker>().setInputData(workDataOf("manual" to true)).setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build())}
}
class QuoteWorker(c:Context,p:WorkerParameters):Worker(c,p){
    companion object {private val lock=java.util.concurrent.locks.ReentrantLock()}
    override fun doWork():ListenableWorker.Result {if(!lock.tryLock())return ListenableWorker.Result.success();try{return refresh()}finally{lock.unlock()}}
    private fun refresh():ListenableWorker.Result {
        val c=applicationContext;val s=Store(c);val p=s.prefs;val manual=inputData.getBoolean("manual",false)
        if(!manual&&!p.getBoolean("auto",true))return ListenableWorker.Result.success()
        val now=System.currentTimeMillis()
        if(now<p.getLong("rate_limit_until",0L)){s.setStatus("Лимит источника · обновление отложено",false,false);return ListenableWorker.Result.success()}
        val economy=p.getBoolean("economy",true);val interval=p.getLong("interval",15).coerceIn(15,1440)
        val cached=s.quotes().associateBy{it.symbol};val assets=s.assets().distinctBy{it.symbol}
        val targetBook=TargetBook(c)
        val due=RefreshPolicy.due((assets.map{it.symbol}+targetBook.all().map{it.symbol}).distinct(),cached.mapValues{it.value.fetched},now,if(manual)60_000L else interval*60_000L-30_000L)
        val leaderDue=p.getBoolean("leaders",true)&&now-p.getLong("leaders_attempt",0L)>=(if(manual)60_000L else if(economy)3_600_000L else interval*60_000L)
        if(due.isEmpty()&&!leaderDue){s.setStatus("Данные актуальны",false,false);return ListenableWorker.Result.success()}
        val start=android.os.SystemClock.elapsedRealtime();val budget=TimeUnit.SECONDS.toMillis(if(manual)100 else 65)
        fun canRun()=!isStopped&&android.os.SystemClock.elapsedRealtime()-start<budget
        val fresh=linkedMapOf<String,Quote>();val leaders=linkedMapOf<String,List<Quote>>();var rateLimited=false
        var batchAvailable=now>=p.getLong("batch_retry_at",0L)
        var calls=0
        p.edit().putString("status","Обновление…").apply()
        try {
            if(batchAvailable)for(group in due.chunked(50)){
                if(!canRun()||rateLimited)break
                try{calls++;Market.batch(group,cached).forEach{fresh[it.symbol]=it}}
                catch(_:RateLimitException){rateLimited=true;break}
                catch(_:Exception){batchAvailable=false;p.edit().putLong("batch_retry_at",now+3_600_000L).apply();break}
            }
            // Avoid an avalanche of individual requests when the unofficial batch endpoint is unavailable.
            val remaining=due.filterNot{it in fresh}
            val fallback=RefreshPolicy.fallback(remaining,p.getInt("fallback_cursor",0),if(manual)24 else 12)
            var attempted=0
            for(symbol in fallback){
                if(!canRun()||rateLimited)break
                attempted++;calls++
                try{val q=Market.quote(symbol);val prior=cached[symbol];if(prior==null||q.time>=prior.time)fresh[symbol]=q}
                catch(_:RateLimitException){rateLimited=true;break}catch(_:Exception){}
            }
            if(remaining.isNotEmpty())p.edit().putInt("fallback_cursor",(p.getInt("fallback_cursor",0).coerceAtLeast(0)+attempted)%remaining.size).apply()
            if(leaderDue&&!rateLimited&&canRun()){
                p.edit().putLong("leaders_attempt",now).apply()
                for(key in listOf("gainers","losers")){
                    if(!canRun()||rateLimited)break
                    try{calls++;leaders[key]=Market.leaders(key=="gainers")}
                    catch(_:RateLimitException){rateLimited=true}catch(_:Exception){}
                }
            }
            if(rateLimited)p.edit().putLong("rate_limit_until",now+30*60_000L).apply()
            val failed=due.size-fresh.size+(if(leaderDue)2-leaders.size else 0)
            val ok=fresh.size+leaders.size
            val status=when{rateLimited->"Лимит источника · обновлено ${fresh.size}/${due.size}";isStopped->"Обновление отложено Android";failed==0->"Обновлено";ok>0->"Частично обновлено · ${fresh.size}/${due.size}";else->"Источник недоступен"}
            s.commitRefresh(fresh.values.toList(),leaders,status,ok>0,failed==0&&!isStopped,calls)
            if(fresh.isNotEmpty()){val values=fresh.values.toList();TargetNotifier.show(c,targetBook.observe(values));PriceAlerts.publish(c,s,values)}
        }finally{if(fresh.isNotEmpty()||leaders.isNotEmpty())StockWidget.updateAll(c)}
        return ListenableWorker.Result.success()
    }
}
