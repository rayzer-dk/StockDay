package dk.stockday.app

import org.junit.Assert.*
import org.junit.Test

class TargetRulesTest {
 private val now=1_800_000_000_000L
 private fun q(price:Double,time:Long,currency:String="USD")=Quote("TEST","Test",price,null,currency,time,time)
 @Test fun fallingTargetAlertsOnceOnlyOnFreshCrossing(){
  val t=TargetRules.create("TEST",85.0,q(109.0,now-1),now)
  assertEquals(-1,t.direction)
  assertFalse(TargetRules.observe(t,q(75.0,now),now+1000).alert)
  val wait=TargetRules.observe(t,q(90.0,now+1),now+1000)
  assertFalse(wait.alert)
  val crossed=TargetRules.observe(wait.state,q(75.0,now+2),now+1000)
  assertTrue(crossed.alert)
  assertFalse(TargetRules.observe(crossed.state,q(74.0,now+3),now+1000).alert)
  val outside=TargetRules.observe(crossed.state,q(95.0,now+4),now+1000)
  assertTrue(TargetRules.observe(outside.state,q(85.0,now+5),now+1000).alert)
 }
 @Test fun risingTargetHasIndependentDirectionAndChecksCurrency(){
  val t=TargetRules.create("TEST",120.0,q(109.0,now-1),now)
  assertEquals(1,t.direction)
  assertFalse(TargetRules.observe(t,q(125.0,now+1,"EUR"),now+1000).alert)
  assertFalse(TargetRules.observe(t,q(115.0,now+1),now+1000).alert)
  assertTrue(TargetRules.observe(t,q(120.0,now+2),now+1000).alert)
 }
 @Test fun anUnarmedTargetUsesFirstNewQuoteWithoutSendingAnAlert(){
  val t=TargetRules.create("TEST",85.0,null,now)
  val first=TargetRules.observe(t,q(90.0,now+1),now+1000)
  assertFalse(first.alert);assertEquals(-1,first.state.direction)
  assertTrue(TargetRules.observe(first.state,q(75.0,now+2),now+1000).alert)
 }
 @Test fun markerShowsSavedDirectionIndependentlyOfLastQuoteAndCrossing() {
  val target=TargetRules.create("TEST",120.0,q(109.0,now-1),now)
  val initial=TargetMarker.from(target)
  assertEquals("↑",initial.glyph)
  assertEquals(initial,TargetMarker.from(TargetRules.observe(target,q(125.0,now+1),now+1).state))
  assertEquals("↓",TargetMarker.from(TargetRules.create("TEST",85.0,q(109.0,now-1),now)).glyph)
  assertEquals("•",TargetMarker.from(TargetRules.create("TEST",85.0,null,now)).glyph)
 }
}
