package dk.stockday.app
object WidgetDensity {
    fun capacity(heightDp:Int,showTime:Boolean):Int=((heightDp-12-(if(showTime&&heightDp>=55)18 else 0))/25).coerceIn(1,10)
}
