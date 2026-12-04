package dk.stockday.app

data class PriceTarget(
    val symbol:String, val level:Double, val baseline:Double?, val currency:String,
    val setAt:Long, val lastQuoteAt:Long=0, val reached:Boolean=false
) {
    val direction:Int get()=baseline?.let{level.compareTo(it)}?:0
}
/** Row presentation only: quote timestamps and alert crossings never change this marker. */
internal data class TargetMarker(val direction:Int,val level:Double,val currency:String) {
    val glyph:String get()=when(direction){1->"↑";-1->"↓";else->"•"}
    val directionLabel:String get()=when(direction){1->"выше";-1->"ниже";else->"направление ещё не определено"}
    companion object { fun from(t:PriceTarget)=TargetMarker(t.direction,t.level,t.currency) }
}
data class TargetDecision(val state:PriceTarget,val alert:Boolean)

object TargetRules {
    private const val MAX_AGE=5*86_400_000L
    private fun valid(q:Quote,now:Long)=q.time>0L&&now-q.time in 0..MAX_AGE&&q.price.isFinite()&&q.price>0&&q.currency.isNotBlank()
    fun create(symbol:String,level:Double,reference:Quote?,now:Long):PriceTarget {
        require(Core.symbol(symbol)==symbol&&level.isFinite()&&level>0)
        val q=reference?.takeIf{it.symbol==symbol&&valid(it,now)}
        return PriceTarget(symbol,level,q?.price?.takeIf{it!=level},q?.currency.orEmpty(),now)
    }
    fun observe(target:PriceTarget,q:Quote,now:Long):TargetDecision {
        if(q.symbol!=target.symbol||!valid(q,now)||q.time<=maxOf(target.setAt,target.lastQuoteAt)||
            (target.currency.isNotBlank()&&target.currency!=q.currency))return TargetDecision(target,false)
        if(target.direction==0){
            val first=q.price.takeIf{it!=target.level}
            return TargetDecision(target.copy(baseline=first,currency=q.currency,lastQuoteAt=q.time),false)
        }
        val onTarget=if(target.direction<0)q.price<=target.level else q.price>=target.level
        return TargetDecision(target.copy(lastQuoteAt=q.time,reached=onTarget),onTarget&&!target.reached)
    }
}
