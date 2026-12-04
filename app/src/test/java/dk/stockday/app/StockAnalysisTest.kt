package dk.stockday.app

import org.junit.Assert.*
import org.junit.Test

class StockAnalysisTest {
 private val today=java.time.LocalDate.of(2026,1,1)
 private val now=today.atTime(12,0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
 private fun series(prices:List<Double>)=PriceHistory(HistoryPeriod.YEAR,"USD","UTC",
  prices.mapIndexed{i,p->HistoryPoint(today.minusDays((prices.size-i).toLong()).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond(),p)})
 @Test fun changingIncompleteBarCannotChangeHistoricalStats(){
  val h=series((1..240).map{it+100.0})
  val same=StockAnalysis.analyze(h,now)
  val unfinished=HistoryPoint(today.atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond(),10000.0)
  assertEquals(same,StockAnalysis.analyze(h.copy(points=h.points+unfinished),now))
  assertEquals(340.0,same.resistance!!,0.0)
  assertTrue(same.momentum20!!>0)
  assertEquals(100.0,same.rsi!!,0.0)
 }
 @Test fun testRequiresEightyDailyClosesAndShowsNoTradeForFlatSeries(){
  assertNull(StockAnalysis.backtest(series(List(79){100.0}),now))
  val result=StockAnalysis.backtest(series(List(85){100.0}),now)!!
  assertEquals(0,result.trades)
  assertEquals(0.0,result.strategy,0.00001)
  assertTrue(result.hold<0)
 }
 @Test fun doesNotDistortHistoricalDataWithIntradayOrMonthlyPrices(){
  val h=series(List(90){100.0})
  assertEquals(0,StockAnalysis.analyze(h.copy(period=HistoryPeriod.ALL),now).samples)
  assertNull(StockAnalysis.backtest(h.copy(period=HistoryPeriod.DAY),now))
 }
}
