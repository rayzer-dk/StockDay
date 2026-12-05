package dk.stockday.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

class WidgetTargetInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = runCatching { verifyRows() }
        val report = Bundle()
        report.putString("stream", result.exceptionOrNull()?.stackTraceToString()
            ?: "Widget target rows OK: above, below, pending, hidden, stale, removed, centered amber dark/light")
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }

    private fun verifyRows() {
        val c = targetContext
        val s = Store(c)
        val targets = TargetBook(c)
        val now = System.currentTimeMillis()
        val symbols = listOf("TESTA", "TESTB", "TESTC", "TESTD")
        val quotes = symbols.map { Quote(it, it, 100.0, 110.0, "USD", now, 1L) }
        symbols.forEach { s.replace(Asset(it, list = "portfolio")) }
        s.saveQuotes(quotes, merge = false)
        val id = 100
        s.prefs.edit().putString("mode_$id", "portfolio").apply()
        check(targets.set("TESTA", 125.0, quotes[0], now))
        check(targets.set("TESTB", 85.0, quotes[1], now))
        check(targets.set("TESTC", 85.0, null, now))
        val factory = StockWidgetRowsService.RowsFactory(c, id)
        try {
            for (dark in listOf(true, false)) {
                s.prefs.edit().putBoolean("dark_$id", dark).apply()
                factory.onDataSetChanged()
                verifyInstalledRows(factory, symbols.zip(listOf("↑", "↓", "•", "")).toMap(),dark)
            }
            check(targets.set("TESTA", null, null))
            factory.onDataSetChanged()
            verifyInstalledRows(factory, symbols.zip(listOf("", "↓", "•", "")).toMap(),false)
        } finally {
            factory.onDestroy()
            symbols.forEach { targets.set(it, null, null) }
        }
    }

    private fun verifyInstalledRows(factory: StockWidgetRowsService.RowsFactory, expected: Map<String, String>, dark: Boolean) {
        val seen = mutableSetOf<String>()
        val c = targetContext
        check(factory.getCount() == expected.size)
        val failure = arrayOfNulls<Throwable>(1)
        runOnMainSync {
            failure[0] = runCatching {
                val parent = FrameLayout(c)
                for (i in 0 until factory.getCount()) {
                    val view = checkNotNull(factory.getViewAt(i)).apply(c, parent)
                    val width = (260 * c.resources.displayMetrics.density).toInt()
                    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    view.layout(0, 0, width, view.measuredHeight)
                    val tickerView = view.findViewById<TextView>(R.id.widget_symbol)
                    val ticker = tickerView.text.toString()
                    check(ticker.endsWith(" ·")) { "Stale quote indicator disappeared: $ticker" }
                    val symbol = ticker.removeSuffix(" ·")
                    val glyph = expected.getValue(symbol)
                    val marker = view.findViewById<TextView>(R.id.widget_target)
                    check(marker.text.toString() == glyph) { "Wrong target marker for $symbol" }
                    check(marker.visibility == if (glyph.isEmpty()) View.INVISIBLE else View.VISIBLE)
                    val price = view.findViewById<TextView>(R.id.widget_price)
                    check(tickerView.right <= marker.left && marker.right <= price.left)
                    check((marker.left + marker.right) / 2.0 / width in 0.30..0.54)
                    check(marker.currentTextColor == if (dark) 0xFFFFC65A.toInt() else 0xFF805100.toInt())
                    check(marker.contentDescription.isNullOrEmpty() == glyph.isEmpty())
                    check(view.findViewById<TextView>(R.id.widget_change).text.startsWith("↓ "))
                    seen.add(symbol)
                }
            }.exceptionOrNull()
        }
        failure[0]?.let { throw it }
        check(seen == expected.keys)
    }
}
