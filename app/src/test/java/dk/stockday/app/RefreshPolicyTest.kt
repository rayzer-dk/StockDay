package dk.stockday.app
import org.junit.Test
import org.junit.Assert.*
class RefreshPolicyTest {
 @Test fun batches(){val items=(1..86).map{"A$it"};assertEquals(listOf(50,36),RefreshPolicy.due(items+items,emptyMap(),1000000,60000).chunked(50).map{it.size})}
 @Test fun recent(){assertEquals(listOf("B"),RefreshPolicy.due(listOf("a","A","B"),mapOf("A" to 990000L),1000000,60000))}
 @Test fun bounded(){assertEquals(listOf("C","D","A"),RefreshPolicy.fallback(listOf("A","B","C","D"),2,3));assertTrue(RefreshPolicy.fallback(emptyList(),2,12).isEmpty())}
 @Test fun missingOrFutureFetchIsDueAfterClockChange(){
     assertEquals(setOf("A","B"),RefreshPolicy.due(listOf("A","B","C"),mapOf("B" to 2_000_000L,"C" to 20_000L),30_000L,60_000L).toSet())
 }
}
