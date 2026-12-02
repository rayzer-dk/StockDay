package dk.stockday.app
import org.junit.Assert.assertEquals
import org.junit.Test
class WidgetDensityTest {
 @Test fun smallWidget(){assertEquals(1,WidgetDensity.capacity(40,false));assertEquals(1,WidgetDensity.capacity(40,true))}
 @Test fun rowsFit(){assertEquals(2,WidgetDensity.capacity(62,false));assertEquals(3,WidgetDensity.capacity(105,true));assertEquals(10,WidgetDensity.capacity(1000,false))}
}
