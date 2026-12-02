package dk.stockday.app
import org.junit.Assert.*
import org.junit.Test
class HistoryPolicyTest {
    @Test fun periodsAreMappedToProviderRanges(){
        assertEquals(listOf("1d","1mo","3mo","1y","max"),HistoryPeriod.entries.map{it.range})
        assertEquals("5m",HistoryPeriod.DAY.interval)
        assertEquals("1mo",HistoryPeriod.ALL.interval)
    }
    @Test fun missingClosesDoNotShiftTimestamps(){
        val points=HistoryPolicy.points(listOf(300,100,200,400,300),listOf(12.0,10.0,null,Double.NaN,13.0))
        assertEquals(listOf(100L,300L),points.map{it.time})
        assertEquals(listOf(10.0,12.0),points.map{it.price})
        val history=PriceHistory(HistoryPeriod.MONTH,"USD","UTC",points)
        assertEquals(20.0,history.percent!!,0.00001)
    }
    @Test fun zeroOrEmptyBaselineHasNoPercent(){
        assertNull(PriceHistory(HistoryPeriod.DAY,"USD","UTC",emptyList()).percent)
        assertNull(PriceHistory(HistoryPeriod.DAY,"USD","UTC",listOf(HistoryPoint(1,0.0),HistoryPoint(2,1.0))).percent)
    }
}
