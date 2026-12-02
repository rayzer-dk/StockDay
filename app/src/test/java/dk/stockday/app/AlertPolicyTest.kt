package dk.stockday.app
import org.junit.Test
import org.junit.Assert.assertEquals
class AlertPolicyTest {
 @Test fun threshold(){assertEquals(1,AlertPolicy.direction(10.0,10));assertEquals(-1,AlertPolicy.direction(-10.0,10));assertEquals(0,AlertPolicy.direction(9.99,10));assertEquals(0,AlertPolicy.direction(null,10));assertEquals(0,AlertPolicy.direction(Double.NaN,10))}
}
