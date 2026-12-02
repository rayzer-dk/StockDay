package dk.stockday.app
import org.junit.Assert.*
import org.junit.Test
class WidgetRowsTest {
    @Test fun allPositionsAreAvailableWithoutTenRowLimit(){
        val assets=(1..86).map{Asset("TEST$it",list="watch",widget=it<=2)}
        assertEquals(86,WidgetRows.select(assets,emptyList(),"watch",true).size)
        assertEquals(2,WidgetRows.select(assets,emptyList(),"watch",false).size)
    }
    @Test fun filtersListAndDeduplicates(){
        val assets=listOf(Asset("AAA",list="portfolio"),Asset("AAA",list="watch"),Asset("BBB",list="watch"))
        assertEquals(listOf("AAA"),WidgetRows.select(assets,emptyList(),"portfolio",true).map{it.first})
        assertEquals(listOf("AAA","BBB"),WidgetRows.select(assets,emptyList(),"all",true).map{it.first})
    }
    @Test fun markedModeUsesBothListsEvenWithLegacyAllFlag(){
        val assets=listOf(Asset("AAA",list="portfolio",widget=false),Asset("AAA",list="watch",widget=true),Asset("BBB",list="portfolio",widget=true),Asset("CCC",list="watch",widget=false))
        assertEquals(listOf("AAA","BBB"),WidgetRows.select(assets,emptyList(),"marked",true).map{it.first})
        assertEquals(listOf("AAA","BBB"),WidgetRows.select(assets,emptyList(),"all",false).map{it.first})
        assertEquals(listOf("BBB"),WidgetRows.select(assets,emptyList(),"portfolio",false).map{it.first})
        assertTrue(WidgetRows.shouldApplySelection("all","watch"))
        assertTrue(WidgetRows.shouldApplySelection("watch","watch"))
        assertFalse(WidgetRows.shouldApplySelection("portfolio","watch"))
        assertFalse(WidgetRows.shouldApplySelection("gainers","watch"))
        assertEquals("all",WidgetRows.appMode("marked"))
    }
}
