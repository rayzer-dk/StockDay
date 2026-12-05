package dk.stockday.app

internal object PriceTargetIcon {
    fun tint(dark:Boolean):Int=if(dark)0xFFFFC65A.toInt() else 0xFF805100.toInt()

    fun res(direction:Int):Int=when(direction) {
        1 -> R.drawable.price_target_up
        -1 -> R.drawable.price_target_down
        else -> R.drawable.price_target_pending
    }
}
