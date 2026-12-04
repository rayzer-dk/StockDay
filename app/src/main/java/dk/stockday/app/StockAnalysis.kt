package dk.stockday.app

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.ln
import kotlin.math.pow

data class TechnicalSnapshot(val samples:Int,val sma20:Double?,val sma50:Double?,val sma200:Double?,
 val momentum20:Double?,val momentum60:Double?,val rsi:Double?,val macd:Double?,val signal:Double?,
 val volatility:Double?,val drawdown:Double?,val support:Double?,val resistance:Double?)
data class BacktestSnapshot(val from:String,val to:String,val strategy:Double,val hold:Double,val drawdown:Double,val trades:Int,val wins:Int)

object StockAnalysis {
    private fun completed(h:PriceHistory,now:Long):List<Pair<java.time.LocalDate,Double>>{
        if(h.period.interval!="1d")return emptyList()
        val exchange=runCatching{ZoneId.of(h.zone)}.getOrDefault(ZoneOffset.UTC)
        val day=Instant.ofEpochMilli(now).atZone(exchange).toLocalDate()
        return h.points.asSequence().filter{it.time in 1..4_102_444_800L&&it.price.isFinite()&&it.price>0}
            .map{Instant.ofEpochSecond(it.time).atZone(exchange).toLocalDate() to it.price}
            .filter{it.first<day}.associate{it}.toSortedMap().entries.takeLastBounded(366)
    }
    private fun <K,V> Set<Map.Entry<K,V>>.takeLastBounded(limit:Int)=toList().takeLast(limit).map{it.key to it.value}
    private fun ema(a:List<Double>,n:Int):List<Double>{
        if(a.size<n)return emptyList()
        var value=a.take(n).average();val out=ArrayList<Double>();out.add(value)
        val k=2.0/(n+1)
        for(i in n until a.size){value+=k*(a[i]-value);out.add(value)}
        return out
    }
    fun analyze(h:PriceHistory,now:Long=System.currentTimeMillis()):TechnicalSnapshot{
        val prices=completed(h,now).map{it.second}
        fun sma(n:Int)=if(prices.size>=n)prices.takeLast(n).average()else null
        fun move(n:Int)=if(prices.size>n)(prices.last()/prices[prices.lastIndex-n]-1)*100 else null
        val rsi=if(prices.size<15)null else{
            val deltas=prices.zipWithNext{a,b->b-a}
            var up=deltas.take(14).sumOf{max(0.0,it)}/14
            var down=deltas.take(14).sumOf{max(0.0,-it)}/14
            for(d in deltas.drop(14)){up=(up*13+max(d,0.0))/14;down=(down*13+max(-d,0.0))/14}
            if(down==0.0){if(up==0.0)50.0 else 100.0}else 100-100/(1+up/down)
        }
        val fast=ema(prices,12);val slow=ema(prices,26)
        val macd=fast.drop(14).zip(slow){a,b->a-b}
        val volatility=if(prices.size<21)null else{
            val returns=prices.takeLast(21).zipWithNext{a,b->ln(b/a)};val mean=returns.average()
            sqrt(returns.sumOf{(it-mean).pow(2)}/(returns.size-1)*252)*100
        }
        var high=0.0;var dd=0.0
        for(price in prices){high=max(high,price);dd=min(dd,(price/high-1)*100)}
        val range=prices.takeLast(20).takeIf{it.size==20}
        return TechnicalSnapshot(prices.size,sma(20),sma(50),sma(200),move(20),move(60),rsi,macd.lastOrNull(),ema(macd,9).lastOrNull(),
            volatility,dd.takeIf{prices.size>=2},range?.minOrNull(),range?.maxOrNull())
    }
    fun backtest(h:PriceHistory,now:Long=System.currentTimeMillis()):BacktestSnapshot?{
        val data=completed(h,now);if(data.size<80)return null
        val p=data.map{it.second};val cost=.002
        var cash=1.0;var shares=0.0;var entry=0.0;var trades=0;var wins=0;var peak=1.0;var drawdown=0.0;var pending=0
        for(i in 20 until p.size){
            val price=p[i]
            if(pending==1&&shares==0.0){entry=cash;shares=cash*(1-cost)/price;cash=0.0}
            else if(pending==-1&&shares>0){cash=shares*price*(1-cost);shares=0.0;trades++;if(cash>entry)wins++}
            val equity=cash+shares*price*(1-cost);peak=max(peak,equity);drawdown=min(drawdown,equity/peak-1)
            val limit=p.subList(i-20,i)
            pending=when{shares==0.0&&price>limit.maxOrNull()!!->1;shares>0.0&&price<limit.takeLast(10).minOrNull()!!->-1;else->0}
        }
        val end=cash+shares*p.last()*(1-cost);val hold=(1-cost).pow(2)*p.last()/p[21]
        return BacktestSnapshot(data[21].first.toString(),data.last().first.toString(),(end-1)*100,(hold-1)*100,drawdown*100,trades,wins)
    }
}
