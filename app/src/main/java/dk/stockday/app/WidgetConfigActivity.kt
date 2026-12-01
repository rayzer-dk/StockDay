package dk.stockday.app
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.*
import android.view.ViewGroup
class WidgetConfigActivity:Activity(){
    override fun onCreate(b:Bundle?){super.onCreate(b);setResult(RESULT_CANCELED);val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID);if(id==AppWidgetManager.INVALID_APPWIDGET_ID||AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider!=android.content.ComponentName(this,StockWidget::class.java)){finish();return}
        val s=Store(this);val p=s.prefs;val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24.dp(),40.dp(),24.dp(),24.dp())};setContentView(root)
        fun heading(t:String){root.addView(TextView(this).apply{text=t;textSize=18f;setPadding(0,12.dp(),0,8.dp())})}
        heading("Настройки виджета");val modes=listOf("portfolio","watch","all","gainers","losers");val names=listOf("Портфель","Наблюдение","Все акции","Лидеры роста (США)","Лидеры падения (США)");val sp=Spinner(this);sp.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,names);sp.setSelection(modes.indexOf(p.getString("mode_$id","portfolio")).coerceAtLeast(0));root.addView(sp)
        val dark=Switch(this).apply{text="Тёмный фон";isChecked=p.getBoolean("dark_$id",true)};root.addView(dark);heading("Непрозрачность фона");val value=TextView(this);val bar=SeekBar(this).apply{max=100;progress=p.getInt("alpha_$id",92)};value.text="${bar.progress}%";root.addView(value);root.addView(bar);bar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,v:Int,u:Boolean){value.text="$v%"};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})
        root.addView(Button(this).apply{text="Сохранить";setOnClickListener{p.edit().putString("mode_$id",modes[sp.selectedItemPosition]).putBoolean("dark_$id",dark.isChecked).putInt("alpha_$id",bar.progress).apply();StockWidget.render(this@WidgetConfigActivity,id);Refresh.schedule(this@WidgetConfigActivity);if(p.getLong("updated",0)==0L)Refresh.now(this@WidgetConfigActivity);setResult(RESULT_OK,Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id));finish()}},ViewGroup.LayoutParams(-1,-2))
    }
    private fun Int.dp()=(this*resources.displayMetrics.density).toInt()
}
