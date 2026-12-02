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
        fun updateAll(c:Context){val m=AppWidgetManager.getInstance(c);m.getAppWidgetIds(ComponentName(c,StockWidget::class.java)).forEach{render(c,it)}}
        fun render(c:Context,id:Int){
            val m=AppWidgetManager.getInstance(c);val s=Store(c);val p=s.prefs;val mode=p.getString("mode_$id","portfolio")?:"portfolio";val dark=p.getBoolean("dark_$id",true);val alpha=p.getInt("alpha_$id",75).coerceIn(0,100)
            val fg=if(dark)Color.WHITE else Color.rgb(16,35,48);val muted=if(dark)0xFFBAC9D5.toInt() else 0xFF486277.toInt();val green=if(dark)0xFF56D6A0.toInt() else 0xFF087A50.toInt();val red=if(dark)0xFFFF8991.toInt() else 0xFFB72236.toInt()
            val rv=RemoteViews(c.packageName,R.layout.stock_widget)
            rv.setInt(R.id.widget_root,"setBackgroundResource",(if(dark)darkGlass else lightGlass)[((alpha+2)/5).coerceIn(0,20)])
            rv.setTextColor(R.id.widget_empty,fg);rv.setTextColor(R.id.widget_time,muted)
            val showTime=p.getBoolean("time_$id",false)
            val all=p.getBoolean("all_$id",false)
            val q=s.quotes().associateBy{it.symbol}
            val rows:List<Pair<String,Quote?>> = if(mode in setOf("gainers","losers"))s.quotes(mode).map{it.symbol to it} else s.assets().filter{(all||it.widget)&&(mode=="all"||it.list==mode)}.distinctBy{it.symbol}.map{it.symbol to q[it.symbol]}
            val opts=m.getAppWidgetOptions(id);val h=opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,48)
            val max=WidgetDensity.capacity(h,showTime)
            val shown=rows.take(max)
            rv.setViewVisibility(R.id.widget_time,if(showTime&&h>=55)View.VISIBLE else View.GONE)
            val fetched=shown.mapNotNull{it.second?.fetched?.takeIf{t->t>0}}.minOrNull()?:0L
            val status=p.getString("status","").orEmpty()
            val stale=shown.any{Core.stale(it.second?.fetched?:0L,System.currentTimeMillis(),p.getLong("interval",15))}
            val stamp=if(fetched==0L) "Нет котировок" else "Данные ${Format.date(fetched)}"
            val hint=when{status=="Обновление…"->" · обновление";stale&&shown.isNotEmpty()->" · устарели";status.contains("недоступ")->" · ошибка";else->""}
            rv.setTextViewText(R.id.widget_time,stamp+hint)
            rv.setViewVisibility(R.id.widget_empty,if(rows.isEmpty())View.VISIBLE else View.GONE)
            rv.setTextViewText(R.id.widget_empty,if(mode in setOf("gainers","losers"))"Нет данных рынка" else "Добавьте акции в StockDay")
            fun activity(symbol:String?=null,request:Int=id):PendingIntent {val i=Intent(c,MainActivity::class.java).setData(android.net.Uri.Builder().scheme("stockday").authority("widget").appendPath(id.toString()).appendPath(symbol?:"list").build()).putExtra("mode",mode).putExtra("symbol",symbol).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP);return PendingIntent.getActivity(c,request,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)}
            rv.setOnClickPendingIntent(R.id.widget_root,activity());rv.setOnClickPendingIntent(R.id.widget_empty,activity());rv.setOnClickPendingIntent(R.id.widget_time,activity())
            val rr=intArrayOf(R.id.r0,R.id.r1,R.id.r2,R.id.r3,R.id.r4,R.id.r5,R.id.r6,R.id.r7,R.id.r8,R.id.r9)
            val ss=intArrayOf(R.id.s0,R.id.s1,R.id.s2,R.id.s3,R.id.s4,R.id.s5,R.id.s6,R.id.s7,R.id.s8,R.id.s9)
            val pp=intArrayOf(R.id.p0,R.id.p1,R.id.p2,R.id.p3,R.id.p4,R.id.p5,R.id.p6,R.id.p7,R.id.p8,R.id.p9)
            val cc=intArrayOf(R.id.c0,R.id.c1,R.id.c2,R.id.c3,R.id.c4,R.id.c5,R.id.c6,R.id.c7,R.id.c8,R.id.c9)
            for(i in 0..9){val row=shown.getOrNull(i);rv.setViewVisibility(rr[i],if(row==null)View.GONE else View.VISIBLE);if(row==null)continue;val qt=row.second;val isStale=qt!=null&&Core.stale(qt.fetched,System.currentTimeMillis(),p.getLong("interval",15));rv.setTextViewText(ss[i],row.first+(if(isStale)" ·" else ""));rv.setTextViewText(pp[i],Format.money(qt?.price)+" "+qt?.currency.orEmpty());rv.setTextViewText(cc[i],(when{qt?.percent==null->"";qt.percent!!>0->"↑ ";qt.percent!!<0->"↓ ";else->""})+Format.change(qt?.percent));rv.setTextColor(ss[i],if(isStale)muted else fg);rv.setTextColor(pp[i],fg);rv.setTextColor(cc[i],when{qt?.percent==null->muted;qt.percent!!>0->green;qt.percent!!<0->red;else->fg});rv.setOnClickPendingIntent(rr[i],activity(row.first,id*31+i+100000))}
            m.updateAppWidget(id,rv)
        }
    }
}
