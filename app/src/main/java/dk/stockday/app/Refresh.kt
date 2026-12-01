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
        val req=PeriodicWorkRequestBuilder<QuoteWorker>(minutes,TimeUnit.MINUTES).setInitialDelay(minutes,TimeUnit.MINUTES).setConstraints(network).build()
        wm.enqueueUniquePeriodicWork("periodic-quotes",if(force)ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,req)
    }
    fun now(c:Context){WorkManager.getInstance(c).enqueueUniqueWork("manual-quotes",ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<QuoteWorker>().setInputData(workDataOf("manual" to true)).setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build())}
}
class QuoteWorker(c:Context,p:WorkerParameters):Worker(c,p){
    companion object {private val lock=java.util.concurrent.locks.ReentrantLock()}
    override fun doWork():ListenableWorker.Result { if(!lock.tryLock())return ListenableWorker.Result.retry();try{return refresh()}finally{lock.unlock()}}
    private fun refresh():ListenableWorker.Result {
        val s=Store(applicationContext);val manual=inputData.getBoolean("manual",false)
        if(!manual&&!s.prefs.getBoolean("auto",true))return ListenableWorker.Result.success()
        val assets=s.assets().distinctBy{it.symbol};var ok=0;var bad=0;var rateLimited=false
        val start=android.os.SystemClock.elapsedRealtime();val budget=TimeUnit.MINUTES.toMillis(7)
        val cached=s.quotes().associateBy{it.symbol};val results=mutableListOf<Quote>()
        s.prefs.edit().putString("status","Обновление…").apply();StockWidget.updateAll(applicationContext)
        try {
            for(a in assets.sortedBy{cached[it.symbol]?.fetched?:0L}){
                if(isStopped||rateLimited||android.os.SystemClock.elapsedRealtime()-start>budget){bad++;continue}
                try{results+=Market.quote(a.symbol);ok++;if(results.size>=10){s.saveQuotes(results.toList());results.clear()}}
                catch(_:RateLimitException){rateLimited=true;bad++}catch(_:Exception){bad++}
            }
            if(results.isNotEmpty())s.saveQuotes(results)
            if(!isStopped&&s.prefs.getBoolean("leaders",true))for(key in listOf("gainers","losers")){
                if(rateLimited||android.os.SystemClock.elapsedRealtime()-start>budget){bad++;continue}
                try {val q=Market.leaders(key=="gainers");s.saveQuotes(q,key,false);ok++}
                catch(_:RateLimitException){rateLimited=true;bad++}catch(_:Exception){bad++}
            }
            if(!isStopped)s.setStatus(Core.refreshStatus(ok,bad,false),ok>0,bad==0&&ok>0) else if(ok>0)s.setStatus("Частично обновлено; повтор при следующем запуске",true,false) else s.setStatus("Обновление отложено Android",false,false)
        }finally{StockWidget.updateAll(applicationContext)}
        return if(isStopped||(!rateLimited&&ok==0&&bad>0&&runAttemptCount<2))ListenableWorker.Result.retry() else ListenableWorker.Result.success()
    }
}
