package dk.stockday.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Format {
    fun money(n:Double?)=n?.let{String.format(Locale.US,"%,.2f",it)}?:"—"
    fun change(n:Double?)=n?.let{String.format(Locale.US,"%+.2f%%",it)}?:"—"
    fun date(t:Long)=if(t<=0)"—" else SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(Date(t))
}
class StockWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){Refresh.schedule(c);ids.forEach{render(c,it)};if(Store(c).prefs.getLong("updated",0)==0L)Refresh.now(c)}
    override fun onAppWidgetOptionsChanged(c:Context,m:AppWidgetManager,id:Int,opts:Bundle){render(c,id)}
    override fun onDeleted(c:Context,ids:IntArray){val e=Store(c).prefs.edit();ids.forEach{e.remove("mode_$it").remove("alpha_$it").remove("dark_$it").remove("time_$it").remove("all_$it")};e.apply()}
    override fun onReceive(c:Context,i:Intent){super.onReceive(c,i);if(i.action=="dk.stockday.REFRESH"){Refresh.now(c);updateAll(c)}}
    companion object {
        private val darkGlass=intArrayOf(R.drawable.widget_glass_dark_0,R.drawable.widget_glass_dark_5,R.drawable.widget_glass_dark_10,R.drawable.widget_glass_dark_15,R.drawable.widget_glass_dark_20,R.drawable.widget_glass_dark_25,R.drawable.widget_glass_dark_30,R.drawable.widget_glass_dark_35,R.drawable.widget_glass_dark_40,R.drawable.widget_glass_dark_45,R.drawable.widget_glass_dark_50,R.drawable.widget_glass_dark_55,R.drawable.widget_glass_dark_60,R.drawable.widget_glass_dark_65,R.drawable.widget_glass_dark_70,R.drawable.widget_glass_dark_75,R.drawable.widget_glass_dark_80,R.drawable.widget_glass_dark_85,R.drawable.widget_glass_dark_90,R.drawable.widget_glass_dark_95,R.drawable.widget_glass_dark_100)
        private val lightGlass=intArrayOf(R.drawable.widget_glass_light_0,R.drawable.widget_glass_light_5,R.drawable.widget_glass_light_10,R.drawable.widget_glass_light_15,R.drawable.widget_glass_light_20,R.drawable.widget_glass_light_25,R.drawable.widget_glass_light_30,R.drawable.widget_glass_light_35,R.drawable.widget_glass_light_40,R.drawable.widget_glass_light_45,R.drawable.widget_glass_light_50,R.drawable.widget_glass_light_55,R.drawable.widget_glass_light_60,R.drawable.widget_glass_light_65,R.drawable.widget_glass_light_70,R.drawable.widget_glass_light_75,R.drawable.widget_glass_light_80,R.drawable.widget_glass_light_85,R.drawable.widget_glass_light_90,R.drawable.widget_glass_light_95,R.drawable.widget_glass_light_100)
        fun ids(c:Context):IntArray=AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c,StockWidget::class.java))
        fun applySelection(c:Context,list:String){
            val p=Store(c).prefs;val edit=p.edit()
            ids(c).forEach{id->
                if(WidgetRows.shouldApplySelection(p.getString("mode_$id","portfolio").orEmpty(),list))edit.putBoolean("all_$id",false)
            }
            edit.apply()
        }
        fun refreshRows(c:Context){
            val m=AppWidgetManager.getInstance(c)
            val widgets=ids(c)
            if(widgets.isNotEmpty())m.notifyAppWidgetViewDataChanged(widgets,R.id.widget_list)
        }
        fun updateAll(c:Context){val m=AppWidgetManager.getInstance(c);m.getAppWidgetIds(ComponentName(c,StockWidget::class.java)).forEach{render(c,it)}}
        fun render(c:Context,id:Int){
            val m=AppWidgetManager.getInstance(c);val s=Store(c);val p=s.prefs;val mode=p.getString("mode_$id","portfolio")?:"portfolio";val dark=p.getBoolean("dark_$id",true);val alpha=p.getInt("alpha_$id",75).coerceIn(0,100)
            val fg=if(dark)Color.WHITE else Color.rgb(16,35,48);val muted=if(dark)0xFFBAC9D5.toInt() else 0xFF486277.toInt()
            val rv=RemoteViews(c.packageName,R.layout.stock_widget)
            rv.setImageViewResource(android.R.id.background,(if(dark)darkGlass else lightGlass)[((alpha+2)/5).coerceIn(0,20)])
            rv.setTextColor(R.id.widget_empty,fg);rv.setTextColor(R.id.widget_time,muted)
            val showTime=p.getBoolean("time_$id",false)
            val shown=WidgetRows.read(s,id)
            val h=m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,48)
            rv.setViewVisibility(R.id.widget_time,if(showTime&&h>=55)View.VISIBLE else View.GONE)
            val fetched=shown.mapNotNull{it.second?.fetched?.takeIf{t->t>0}}.minOrNull()?:0L
            val status=p.getString("status","").orEmpty()
            val stale=shown.any{Core.stale(it.second?.fetched?:0L,System.currentTimeMillis(),p.getLong("interval",15))}
            val stamp=if(fetched==0L) "Нет котировок" else "Данные ${Format.date(fetched)}"
            val hint=when{status=="Обновление…"->" · обновление";stale&&shown.isNotEmpty()->" · устарели";status.contains("недоступ")->" · ошибка";else->""}
            rv.setTextViewText(R.id.widget_time,stamp+hint)
            rv.setViewVisibility(R.id.widget_empty,if(shown.isEmpty())View.VISIBLE else View.GONE)
            rv.setTextViewText(R.id.widget_empty,if(mode in setOf("gainers","losers"))"Нет данных рынка" else if(mode=="marked"||!p.getBoolean("all_$id",true))"Нет отмеченных акций" else c.getString(R.string.widget_add_stocks))
            fun activity(symbol:String?=null,request:Int=id):PendingIntent {val i=Intent(c,MainActivity::class.java).setData(android.net.Uri.Builder().scheme("stockday").authority("widget").appendPath(id.toString()).appendPath(symbol?:"list").build()).putExtra("mode",WidgetRows.appMode(mode)).putExtra("symbol",symbol).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP);return PendingIntent.getActivity(c,request,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)}
            rv.setOnClickPendingIntent(R.id.widget_root,activity());rv.setOnClickPendingIntent(R.id.widget_empty,activity());rv.setOnClickPendingIntent(R.id.widget_time,activity())
            val adapter=Intent(c,StockWidgetRowsService::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
                .setData(android.net.Uri.parse("stockday://rows/$id"))
            rv.setRemoteAdapter(R.id.widget_list,adapter)
            rv.setEmptyView(R.id.widget_list,R.id.widget_empty)
            val templateIntent=Intent(c,MainActivity::class.java).setData(android.net.Uri.parse("stockday://widget/$id/row"))
                .putExtra("mode",WidgetRows.appMode(mode)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val templateFlags=PendingIntent.FLAG_UPDATE_CURRENT or (if(android.os.Build.VERSION.SDK_INT>=31)PendingIntent.FLAG_MUTABLE else 0)
            rv.setPendingIntentTemplate(R.id.widget_list,PendingIntent.getActivity(c,id+200000,templateIntent,templateFlags))
            m.updateAppWidget(id,rv)
            m.notifyAppWidgetViewDataChanged(id,R.id.widget_list)
        }
    }
}
