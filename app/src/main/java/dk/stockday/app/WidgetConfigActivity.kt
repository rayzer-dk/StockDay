package dk.stockday.app
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.*
class WidgetConfigActivity:Activity(){
    override fun onCreate(b:Bundle?){
        super.onCreate(b);setResult(RESULT_CANCELED)
        val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
        if(id==AppWidgetManager.INVALID_APPWIDGET_ID||AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider!=android.content.ComponentName(this,StockWidget::class.java)){finish();return}
        val p=Store(this).prefs;val night=p.getBoolean("theme",false);val fg=Color.parseColor(if(night)"#EDF4FA" else "#152839");val bg=Color.parseColor(if(night)"#101821" else "#F0F3F6");val surface=Color.parseColor(if(night)"#1A2735" else "#FFFFFF");val accent=Color.parseColor(if(night)"#61D9AD" else "#087F69")
        val scroll=ScrollView(this).apply{setBackgroundColor(bg);isFillViewport=true}
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(16.dp(),12.dp(),16.dp(),16.dp())};scroll.addView(root);setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener{v,i->if(android.os.Build.VERSION.SDK_INT>=30){val x=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());v.setPadding(x.left,x.top,x.right,x.bottom)}else{v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)};i};scroll.requestApplyInsets()
        if(android.os.Build.VERSION.SDK_INT>=30)window.insetsController?.setSystemBarsAppearance(if(night)0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        fun heading(t:String,size:Float=14f){root.addView(TextView(this).apply{text=t;textSize=size;setTextColor(fg);setTypeface(null,Typeface.BOLD);setPadding(0,8.dp(),0,4.dp())})}
        heading("Настройки виджета",21f)
        val modes=listOf("portfolio","watch","all","marked","gainers","losers");val names=listOf("Портфель","Наблюдение","Все акции","Отмеченные акции (из обоих списков)","Лидеры роста (США)","Лидеры падения (США)")
        heading("Список акций");val group=RadioGroup(this);for((i,n) in names.withIndex())group.addView(RadioButton(this).apply{this.id=100+i;text=n;textSize=14f;setTextColor(fg);buttonTintList=ColorStateList.valueOf(accent);minHeight=40.dp()});group.check(100+modes.indexOf(p.getString("mode_$id","portfolio")).coerceAtLeast(0));root.addView(group)
        val dark=Switch(this).apply{text="Тёмный фон виджета";setTextColor(fg);isChecked=p.getBoolean("dark_$id",true);thumbTintList=ColorStateList.valueOf(accent);minHeight=44.dp()};root.addView(dark)
        val showTime=Switch(this).apply{text="Показывать время обновления";setTextColor(fg);isChecked=p.getBoolean("time_$id",false);thumbTintList=ColorStateList.valueOf(accent);minHeight=44.dp()};root.addView(showTime)
        val markedOnly=Switch(this).apply{text="Только отмеченные в выбранном списке";setTextColor(fg);isChecked=!p.getBoolean("all_$id",true);thumbTintList=ColorStateList.valueOf(accent);minHeight=44.dp()};root.addView(markedOnly)
        val count=TextView(this).apply{setTextColor(fg);textSize=12f;setPadding(0,4.dp(),0,6.dp())};root.addView(count)
        val store=Store(this)
        fun selectedMode()=modes[(group.checkedRadioButtonId-100).coerceIn(0,modes.lastIndex)]
        fun updateSelection(){
            val mode=selectedMode()
            markedOnly.visibility=if(mode in setOf("portfolio","watch","all"))android.view.View.VISIBLE else android.view.View.GONE
            val n=if(mode in setOf("gainers","losers"))store.quotes(mode).size else WidgetRows.select(store.assets(),emptyList(),mode,!markedOnly.isChecked).size
            count.text="В виджете: $n акций"
        }
        group.setOnCheckedChangeListener{_,_->updateSelection()};markedOnly.setOnCheckedChangeListener{_,_->updateSelection()};updateSelection()
        heading("Непрозрачность фона");val value=TextView(this).apply{setTextColor(fg);gravity=Gravity.END};val bar=SeekBar(this).apply{max=20;progress=((p.getInt("alpha_$id",75)+2)/5).coerceIn(0,20);progressTintList=ColorStateList.valueOf(accent);thumbTintList=ColorStateList.valueOf(accent)};value.text="${bar.progress*5}%";root.addView(value);root.addView(bar);bar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,v:Int,u:Boolean){value.text="${v*5}%"};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})
        val note=TextView(this).apply{text="Прокручивайте список внутри виджета. Настройки доступны при удержании, если это поддерживает главный экран, или через раздел «Виджеты» в StockDay. Выберите «Отмеченные акции», чтобы показывать позиции, для которых включено «Показывать в виджете» в редакторе.";setTextColor(fg);textSize=12f;setPadding(0,8.dp(),0,8.dp())};root.addView(note)
        val save=TextView(this).apply{text="Сохранить";val check=getDrawable(R.drawable.lucide_check)?.mutate();check?.setTint(if(night)bg else Color.WHITE);check?.setBounds(0,0,20.dp(),20.dp());setCompoundDrawables(check,null,null,null);setPadding(12.dp(),0,12.dp(),0);setTextColor(if(night)bg else Color.WHITE);textSize=14f;gravity=Gravity.CENTER;minHeight=46.dp();background=GradientDrawable().apply{setColor(accent);cornerRadius=10.dp().toFloat()};setOnClickListener{p.edit().putString("mode_$id",modes[(group.checkedRadioButtonId-100).coerceIn(0,modes.lastIndex)]).putBoolean("dark_$id",dark.isChecked).putInt("alpha_$id",bar.progress*5).putBoolean("time_$id",showTime.isChecked).putBoolean("all_$id",!markedOnly.isChecked).apply();StockWidget.render(this@WidgetConfigActivity,id);Refresh.schedule(this@WidgetConfigActivity);if(p.getLong("updated",0)==0L)Refresh.now(this@WidgetConfigActivity);setResult(RESULT_OK,Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id));finish()}}
        root.addView(save,LinearLayout.LayoutParams(-1,-2).apply{topMargin=12.dp()})
    }
    private fun Int.dp()=(this*resources.displayMetrics.density).toInt()
}
