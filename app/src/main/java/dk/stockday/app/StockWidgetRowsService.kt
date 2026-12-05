package dk.stockday.app

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

object WidgetRows {
    fun select(assets:List<Asset>, quotes:List<Quote>, mode:String, all:Boolean):List<Pair<String,Quote?>> {
        val bySymbol=quotes.associateBy{it.symbol}
        return assets.filter{(if(mode=="marked")it.widget else all||it.widget)&&(mode in setOf("all","marked")||it.list==mode)}.distinctBy{it.symbol}.map{it.symbol to bySymbol[it.symbol]}
    }
    fun shouldApplySelection(mode:String,list:String)=mode=="all"||mode==list
    fun appMode(mode:String)=if(mode=="marked")"all" else mode
    fun read(s:Store,id:Int):List<Pair<String,Quote?>> {
        val p=s.prefs
        val mode=p.getString("mode_$id","portfolio")?:"portfolio"
        return if(mode in setOf("gainers","losers")) s.quotes(mode).map{it.symbol to it}
        else select(s.assets(),s.quotes(),mode,p.getBoolean("all_$id",true))
    }
}
class StockWidgetRowsService:RemoteViewsService(){
    override fun onGetViewFactory(intent:Intent):RemoteViewsFactory =
        RowsFactory(applicationContext,intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID))
    internal class RowsFactory(private val context:Context,private val id:Int):RemoteViewsFactory{
        private var rows:List<Pair<String,Quote?>> = emptyList()
        private var targets=emptyMap<String,TargetMarker>()
        private var dark=true
        private var interval=15L
        private var now=0L
        override fun onCreate(){}
        override fun onDataSetChanged(){
            val s=Store(context)
            dark=s.prefs.getBoolean("dark_$id",true)
            interval=s.prefs.getLong("interval",15)
            now=System.currentTimeMillis()
            rows=WidgetRows.read(s,id)
            targets=TargetBook(context).markers()
        }
        override fun onDestroy(){rows=emptyList();targets=emptyMap()}
        override fun getCount()=rows.size
        override fun getViewTypeCount()=1
        override fun hasStableIds()=false
        override fun getItemId(position:Int)=position.toLong()
        override fun getLoadingView():RemoteViews?=null
        override fun getViewAt(position:Int):RemoteViews?{
            val row=rows.getOrNull(position)?:return null
            val q=row.second
            val target=targets[row.first]
            val fg=if(dark)Color.WHITE else Color.rgb(16,35,48)
            val muted=if(dark)0xFFBAC9D5.toInt() else 0xFF486277.toInt()
            val green=if(dark)0xFF56D6A0.toInt() else 0xFF087A50.toInt()
            val red=if(dark)0xFFFF8991.toInt() else 0xFFB72236.toInt()
            val stale=q!=null&&Core.stale(q.fetched,now,interval)
            val percent=q?.percent
            val direction=when{percent==null->"";percent>0->"↑ ";percent<0->"↓ ";else->""}
            return RemoteViews(context.packageName,R.layout.stock_widget_row).apply{
                setTextViewText(R.id.widget_symbol,row.first+(if(stale)" ·" else ""))
                setViewVisibility(R.id.widget_target,if(target==null)View.INVISIBLE else View.VISIBLE)
                setImageViewIcon(R.id.widget_target,target?.let{
                    Icon.createWithResource(context,PriceTargetIcon.res(it.direction)).setTint(PriceTargetIcon.tint(dark))
                })
                setContentDescription(R.id.widget_target,target?.let{"Цель: ${it.directionLabel}"}.orEmpty())
                setTextViewText(R.id.widget_price,Format.money(q?.price)+" "+q?.currency.orEmpty())
                setTextViewText(R.id.widget_change,direction+Format.change(percent))
                setTextColor(R.id.widget_symbol,if(stale)muted else fg)
                setTextColor(R.id.widget_price,when{percent==null->fg;percent>0->green;percent<0->red;else->fg})
                setTextColor(R.id.widget_change,when{percent==null->muted;percent>0->green;percent<0->red;else->fg})
                setOnClickFillInIntent(R.id.widget_row,Intent().putExtra("symbol",row.first))
            }
        }
    }
}
