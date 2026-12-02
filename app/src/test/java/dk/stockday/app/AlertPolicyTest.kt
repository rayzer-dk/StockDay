package dk.stockday.app
import org.junit.Test
import org.junit.Assert.assertEquals
class AlertPolicyTest {
 @Test fun threshold(){assertEquals(1,AlertPolicy.direction(10.0,10));assertEquals(-1,AlertPolicy.direction(-10.0,10));assertEquals(0,AlertPolicy.direction(9.99,10));assertEquals(0,AlertPolicy.direction(null,10));assertEquals(0,AlertPolicy.direction(Double.NaN,10))}

    @org.junit.Test fun notificationScopesAndDuplicateSymbols(){
        val assets=listOf(Asset("AAA",list="portfolio"),Asset("AAA",list="watch"),Asset("BBB",list="watch"),Asset("CCC",list="portfolio"))
        org.junit.Assert.assertEquals(setOf("AAA","CCC"),AlertPolicy.symbols(assets,"portfolio"))
        org.junit.Assert.assertEquals(setOf("AAA","BBB"),AlertPolicy.symbols(assets,"watch"))
        org.junit.Assert.assertEquals(setOf("AAA","BBB","CCC"),AlertPolicy.symbols(assets,"all"))
        org.junit.Assert.assertEquals("watch",AlertPolicy.scope(null))
        org.junit.Assert.assertEquals("watch",AlertPolicy.scope("invalid"))
    }
}
