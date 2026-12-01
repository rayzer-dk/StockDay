package dk.stockday.app
import org.junit.Test
import org.junit.Assert.*
class CoreTest {
 @Test fun normalizedDuplicates(){val old=Asset("aapl","Apple","portfolio",2.0,100.0);val rows=Core.merge(listOf(old),listOf(Asset(" AAPL ",list="portfolio"),Asset("AAPL")));assertEquals(2,rows.size);assertEquals("Apple",rows.first().name);assertEquals(2.0,rows.first().shares!!,0.0)}
 @Test fun csvRoundTrip(){val a=Asset("NOVO-B.CO","Novo, Nordisk", "portfolio",2.0,200.0,false);assertEquals(listOf(a),Core.parseCsv(Core.exportCsv(listOf(a)),"watch"))}
 @Test fun calculations(){val q=Quote("AAPL","",120.0,100.0,"USD",0,0);assertEquals(20.0,q.percent!!,0.001);assertEquals(40.0,Core.pnl(Asset("AAPL",shares=2.0,cost=100.0),q)!!,0.001);assertNull(q.copy(previous=null).percent)}
 @Test fun rejectsBadData(){assertNull(Core.symbol("https://example.com"));assertNull(Core.number("NaN"));assertNull(Core.number("-2"))}
 @Test fun importKeepsWidgetSelection(){val a=Asset("AAPL",list="portfolio",widget=false);assertFalse(Core.merge(listOf(a),Core.parseCsv("ticker\nAAPL\n","portfolio")).single().widget);assertTrue(Core.merge(listOf(a),Core.parseCsv("ticker,widget\nAAPL,true\n","portfolio")).single().widget)}
 @Test fun staleQuote(){assertTrue(Core.stale(0,1000,15));assertFalse(Core.stale(1000,1801000,15));assertTrue(Core.stale(1000,1801001,15))}
 @Test fun partialRefresh(){assertEquals("Часть данных недоступна (2)",Core.refreshStatus(1,2,false));assertEquals("Источник недоступен",Core.refreshStatus(0,2,false))}
}
