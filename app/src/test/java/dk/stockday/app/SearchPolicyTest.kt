package dk.stockday.app
import org.junit.Assert.*
import org.junit.Test
class SearchPolicyTest {
    private fun quote(symbol:String,fetched:Long,time:Long=1)=Quote(symbol,symbol,12.0,10.0,"USD",time,fetched)
    @Test fun exactTickerFirstAndNoDuplicates(){
        val hits=listOf(SearchHit("ABC","TR Company","NYSE"),SearchHit("TR","Tootsie","NYSE"),SearchHit("TR","Other","NYSE"),SearchHit("TRA","Other","NYSE"))
        assertEquals(listOf("TR","TRA","ABC"),SearchPolicy.rank(hits,"tr").map{it.symbol})
    }
    @Test fun cachedQuotesAndMissingPrices(){
        val a=quote("AAA",100_000)
        val hits=listOf(SearchHit("AAA","A",""),SearchHit("BBB","B",""))
        assertEquals(listOf("BBB"),SearchPolicy.due(hits,mapOf("AAA" to a),120_000))
        assertEquals(a,SearchPolicy.newest(a,quote("AAA",120_000,0)))
        assertEquals(listOf("AAA"),SearchPolicy.local(listOf(Asset("AAA","Company")), "com",mapOf("AAA" to a)).map{it.symbol})
    }
    @Test fun purchaseCurrencyPreserved(){
        val a=Asset("AAA",cost=185.0,currency="USD")
        assertEquals("Пок. 185.00",SearchPolicy.purchase(a,"USD"))
        assertEquals("Пок. 185.00 USD",SearchPolicy.purchase(a,"DKK"))
    }
}
