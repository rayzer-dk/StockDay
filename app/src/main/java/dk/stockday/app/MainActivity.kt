package dk.stockday.app

import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.app.Dialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.Drawable
import android.content.res.Configuration

class MainActivity:AppCompatActivity(){
    private lateinit var store:Store
    private val targetBook by lazy{TargetBook(this)}
    private var pendingAlert:String?=null
    private var highlightedAlert:String?=null
    private var highlightStart=0L
    private val expireHighlight=Runnable{
        val old=highlightedAlert
        highlightedAlert=null
        liveAdapter?.rebindHighlight(old)
    }
    private lateinit var root:LinearLayout
    private var currentScroll:RecyclerView?=null
    private data class StockRow(val asset:Asset?,val quote:Quote?,val symbol:String,val name:String,val marker:TargetMarker?)
    private var targetMarkers=emptyMap<String,TargetMarker>()
    private var rows=mutableListOf<StockRow>()
    private var animationBaseline=emptyMap<String,Double>()
    private var swipe:SwipeRefreshLayout?=null
    private var lastPrices=emptyMap<String,Double>()
    private var animatedPrices=0
    private var animatePage=false
    private var renderedMode:String?=null
    private var mode="portfolio";private var dark=false;private var selected:String?=null
    private var filter="";private var sort="ticker";private var compact=true
    private var bg=0;private var card=0;private var fg=0;private var muted=0;private var accent=0;private var green=0;private var red=0
    private val ui=Handler(Looper.getMainLooper());private val net=Executors.newFixedThreadPool(2)
    private val diffExecutor=Executors.newSingleThreadExecutor()
    private var dialog:Dialog?=null
    private var foreground=false
    private var statusText:TextView?=null
    private var statusProgress:View?=null
    private var liveAdapter:StockRowsAdapter?=null
    private var renderedHeader:Any?=null
    private val rerender=Runnable{if(foreground&&!isFinishing&&!isDestroyed)render(true)}
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,k->
        if(foreground){
            when(k){
                "updated","status"->ui.post{if(foreground)updateStatus()}
                "assets","quotes","gainers","losers"->{
                    if(k=="assets"||k=="quotes"&&mode !in setOf("gainers","losers")||k==mode){
                        ui.removeCallbacks(rerender);ui.postDelayed(rerender,350)
                    }
                }
            }
        }
    }
    private val targetListener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(foreground&&(key==null||key=="targets")) {
            val next=targetBook.markers()
            if(next!=targetMarkers){targetMarkers=next;render(true)}
        }
    }
    override fun onCreate(b:Bundle?){super.onCreate(b);store=Store(this);mode=b?.getString("mode")?:"portfolio";if(b==null)readIntent(intent);Refresh.schedule(this);if(store.prefs.getLong("updated",0L)==0L)Refresh.now(this)}
    override fun onStart(){super.onStart();foreground=true;store.prefs.registerOnSharedPreferenceChangeListener(listener);targetBook.register(targetListener);targetMarkers=targetBook.markers();render()}
    override fun onStop(){foreground=false;store.prefs.unregisterOnSharedPreferenceChangeListener(listener);targetBook.unregister(targetListener);ui.removeCallbacks(rerender);currentScroll?.animate()?.cancel();super.onStop()}
    override fun onNewIntent(i:Intent){super.onNewIntent(i);setIntent(i);readIntent(i);if(foreground)render()}
    private fun readIntent(i:Intent){
        mode=i.getStringExtra("mode")?.takeIf{it in listOf("portfolio","watch","all","gainers","losers")}?:mode
        val symbol=i.getStringExtra("symbol")?.let(Core::symbol)
        val alert=i.data?.let{it.scheme=="stockday"&&it.authority in setOf("price-target","price-move")&&it.lastPathSegment==symbol}==true
        selected=if(alert)null else symbol
        if(!alert||symbol==null)return
        dialog?.dismiss();filter=""
        val positions=store.assets().filter{it.symbol==symbol}
        if(mode!="all"&&positions.none{it.list==mode}&&positions.isNotEmpty())
            mode=positions.firstOrNull{it.list=="portfolio"}?.list?:positions.first().list
        pendingAlert=symbol
    }
    override fun onSaveInstanceState(b:Bundle){b.putString("mode",mode);super.onSaveInstanceState(b)}
    override fun onDestroy(){store.prefs.unregisterOnSharedPreferenceChangeListener(listener);ui.removeCallbacksAndMessages(null);net.shutdownNow();diffExecutor.shutdownNow();super.onDestroy()}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun color(s:String)=Color.parseColor(s)
    private fun palette(){compact=store.prefs.getBoolean("compact",true);dark=store.prefs.getBoolean("theme",false);bg=color(if(dark)"#101822" else "#EAF0F5");card=color(if(dark)"#1B2A38" else "#FFFFFF");fg=color(if(dark)"#EDF4FA" else "#152839");muted=color(if(dark)"#A4B5C5" else "#526779");accent=color(if(dark)"#61D9AD" else "#087F69");green=color(if(dark)"#64D9A5" else "#087950");red=color(if(dark)"#FF8991" else "#B7253A")}
    private fun shape(c:Int,r:Int=16)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    private fun vertical()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun horizontal()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun label(s:String,size:Int=14,c:Int=fg,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(c);if(bold)setTypeface(null,Typeface.BOLD);gravity=Gravity.CENTER_VERTICAL}
    private fun glass(r:Int=18,opacity:Int=220):GradientDrawable {
        val top=if(dark)color("#35485A") else color("#FFFFFF");val bottom=if(dark)color("#152332") else color("#E8F0F6")
        fun tint(c:Int)=Color.argb(opacity,Color.red(c),Color.green(c),Color.blue(c))
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(tint(top),tint(bottom))).apply{cornerRadius=dp(r).toFloat();setStroke(dp(1).coerceAtLeast(1),if(dark)0x284F738A else 0xBFFFFFFF.toInt())}
    }
    private fun backdrop()=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(color(if(dark)"#172C39" else "#DDEBF0"),bg,color(if(dark)"#111925" else "#F1F4F8")))
    private fun ripple(base:Int,r:Int=10)=RippleDrawable(ColorStateList.valueOf(if(dark)0x2461D9AD else 0x19087F69),if(base==card)glass(r) else shape(base,r),shape(Color.WHITE,r))
    private fun clearRipple()=RippleDrawable(ColorStateList.valueOf(if(dark)0x2861D9AD else 0x18087F69),null,shape(Color.WHITE,12))
    private fun glyph(id:Int,c:Int=accent,size:Int=20):Drawable?=getDrawable(id)?.mutate()?.apply{setTint(c);setBounds(0,0,dp(size),dp(size))}
    private fun themed()=ContextThemeWrapper(this,if(dark)R.style.StockDayDark else R.style.StockDayLight)
    private fun iconBtn(id:Int,description:String,on:()->Unit)=MaterialButton(themed()).apply{
        text="";icon=glyph(id,accent,20);iconTint=ColorStateList.valueOf(accent);iconSize=dp(20);iconGravity=MaterialButton.ICON_GRAVITY_TEXT_START;iconPadding=0
        setInsetTop(0);setInsetBottom(0);setPadding(0,0,0,0);minWidth=0;minHeight=0;minimumWidth=0;minimumHeight=0;cornerRadius=dp(18);strokeWidth=0;elevation=0f
        backgroundTintList=ColorStateList.valueOf(Color.TRANSPARENT);rippleColor=ColorStateList.valueOf(if(dark)0x2861D9AD else 0x18087F69)
        contentDescription=description;tooltipText=description;setOnClickListener{on()}
    }
    private fun addIcon(parent:LinearLayout,id:Int,description:String,on:()->Unit){parent.addView(iconBtn(id,description,on),LinearLayout.LayoutParams(dp(44),dp(44)).apply{if(parent.childCount>0)marginStart=dp(2)})}
    private fun textIcon(v:TextView,id:Int,c:Int=accent,size:Int=16){if(v is MaterialButton){v.icon=glyph(id,c,size);v.iconTint=ColorStateList.valueOf(c);v.iconSize=dp(size);v.iconPadding=dp(4);v.iconGravity=MaterialButton.ICON_GRAVITY_TEXT_START}else{v.setCompoundDrawables(glyph(id,c,size),null,null,null);v.compoundDrawablePadding=dp(5)}}
    private fun button(s:String,on:()->Unit)=MaterialButton(themed()).apply{
        text=s;isAllCaps=false;setTextColor(accent);textSize=13f;gravity=Gravity.CENTER;setTypeface(null,Typeface.BOLD);minHeight=dp(44);minimumHeight=dp(44);minWidth=0;minimumWidth=0;setInsetTop(0);setInsetBottom(0);setPadding(dp(6),0,dp(6),0);cornerRadius=dp(14);strokeWidth=0;elevation=0f
        backgroundTintList=ColorStateList.valueOf(if(dark)color("#243547") else color("#E8F0F2"));rippleColor=ColorStateList.valueOf(if(dark)0x2861D9AD else 0x18087F69)
        when(s){"Сохранить","Применить","OK"->textIcon(this,R.drawable.lucide_check);"Закрыть","Отмена"->textIcon(this,R.drawable.lucide_close);"Найти акцию"->textIcon(this,R.drawable.lucide_search);"Удалить","Удалить из списка"->textIcon(this,R.drawable.lucide_trash)};setOnClickListener{on()}
    }
    private fun sheetAction(row:LinearLayout,v:MaterialButton,w:Float=1f){
        v.textSize=12f;v.maxLines=1;v.setPadding(dp(4),0,dp(4),0)
        v.iconSize=dp(14);v.iconPadding=dp(3);v.cornerRadius=dp(10)
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(v,10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        row.addView(v,LinearLayout.LayoutParams(0,dp(48),w).apply{if(row.childCount>0)marginStart=dp(6)})
    }
    private fun primaryAction(v:MaterialButton){
        val tint=if(dark)bg else Color.WHITE
        fillButton(v,accent,10);v.setTextColor(tint);textIcon(v,R.drawable.lucide_check,tint,14)
    }
    private fun secondaryAction(v:MaterialButton,icon:Int){
        fillButton(v,if(dark)color("#2B4053") else color("#F0F6F7"),10)
        v.strokeWidth=dp(1).coerceAtLeast(1)
        v.strokeColor=ColorStateList.valueOf(if(dark)color("#8BADBC") else color("#537B84"))
        v.setTextColor(accent);textIcon(v,icon,accent,14)
    }
    private fun warningAction(v:MaterialButton,icon:Int){
        fillButton(v,if(dark)color("#422E3B") else color("#F8E8EB"),10)
        v.setTextColor(red);textIcon(v,icon,red,14)
    }
    private fun fillButton(v:MaterialButton,c:Int,r:Int=14){v.backgroundTintList=ColorStateList.valueOf(c);v.cornerRadius=dp(r)}
    private fun requestRefresh(){swipe?.isRefreshing=true;Refresh.now(this);ui.postDelayed({if(store.prefs.getString("status","")!="Обновление…")swipe?.isRefreshing=false},2500)}
    private fun switchTheme(){store.prefs.edit().putBoolean("theme",!dark).apply();animatePage=true;render()}
    private fun navigate(key:String){mode=key;selected=null;filter="";highlightedAlert=null;pendingAlert=null;ui.removeCallbacks(expireHighlight);animatePage=true;render()}
    private fun moveChevron(v:TextView,id:Int,c:Int){if(v is MaterialButton){textIcon(v,id,c,15);v.iconGravity=MaterialButton.ICON_GRAVITY_TEXT_END}else{v.setCompoundDrawables(null,null,glyph(id,c,15),null);v.compoundDrawablePadding=dp(3)}}
    private fun wide(parent:LinearLayout,v:View,margin:Int=6){val child=if(v is TextInputEditText){TextInputLayout(themed(),null,com.google.android.material.R.attr.textInputOutlinedStyle).apply{hint=v.hint;v.hint=null;boxBackgroundMode=TextInputLayout.BOX_BACKGROUND_OUTLINE;setBoxCornerRadii(dp(12).toFloat(),dp(12).toFloat(),dp(12).toFloat(),dp(12).toFloat());boxStrokeColor=accent;defaultHintTextColor=ColorStateList.valueOf(muted);addView(v,LinearLayout.LayoutParams(-1,-2))}}else v;parent.addView(child,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(margin)})}
    private fun block(parent:LinearLayout):LinearLayout=vertical().apply{background=glass();setPadding(dp(10),dp(if(compact)6 else 10),dp(8),dp(if(compact)6 else 10));wide(parent,this,4)}
    private fun weight(parent:LinearLayout,v:View,w:Float=1f){parent.addView(v,LinearLayout.LayoutParams(0,-2,w).apply{if(parent.childCount>0)marginStart=dp(4)})}
    private fun profitLabel(value:Double?,currency:String,size:Int=12):TextView {
        val tint=changeColor(value)
        val amount=if(value!=null&&value>0)"+"+Format.money(value) else Format.money(value)
        return label((amount+" "+currency).trim(),size,tint,true).apply{
            includeFontPadding=false;gravity=Gravity.END;maxLines=1
            textIcon(this,R.drawable.lucide_profit,tint,13);compoundDrawablePadding=dp(3)
            contentDescription="Прибыль/убыток: "+(amount+" "+currency).trim()
        }
    }
    private fun changeColor(n:Double?)=when{n==null->muted;n>0->green;n<0->red;else->muted}
    private fun updateStatus(){val status=store.prefs.getString("status","Нет котировок").orEmpty();val updated=store.prefs.getLong("updated",0);statusText?.text=(if(updated>0)"Данные: ${Format.date(updated)} · " else "")+status;statusProgress?.visibility=if(status=="Обновление…")View.VISIBLE else View.INVISIBLE;val busy=status=="Обновление…";if(swipe?.isRefreshing!=busy)swipe?.isRefreshing=busy}
    private fun render(live:Boolean=false){
        val reuse=live&&pendingAlert==null&&renderedMode==mode&&currentScroll!=null&&liveAdapter!=null;val previousState=if(!reuse&&renderedMode==mode)currentScroll?.layoutManager?.onSaveInstanceState() else null;renderedMode=mode;palette();animatedPrices=0;animationBaseline=lastPrices;rows=mutableListOf()
        if(!reuse){
        val frame=vertical().apply{background=backdrop()}
        val chrome=vertical().apply{setPadding(dp(10),dp(2),dp(10),dp(4));background=glass(18,238)}
        frame.addView(chrome)
        val header=horizontal()
        val brand=label(getString(R.string.app_name),if(resources.configuration.screenWidthDp<350)15 else 21,fg,true).apply{
            setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;gravity=Gravity.CENTER_VERTICAL
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this,11,if(resources.configuration.screenWidthDp<350)15 else 21,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        header.addView(brand,LinearLayout.LayoutParams(0,dp(44),1f))
        addIcon(header,R.drawable.lucide_refresh,"Обновить котировки"){requestRefresh()}
        addIcon(header,if(dark)R.drawable.lucide_sun else R.drawable.lucide_moon,"Переключить тему"){switchTheme()}
        addIcon(header,R.drawable.lucide_monitor,"Виджеты"){widgetSettings()}
        addIcon(header,R.drawable.lucide_bell,"Уведомления"){targets()}
        addIcon(header,R.drawable.lucide_settings,"Настройки"){settings()}
        wide(chrome,header,4)
        val tabs=horizontal().apply{background=glass(22,180);setPadding(dp(3),dp(3),dp(3),dp(3))}
        for((key,name,id) in listOf(Triple("portfolio","Портфель",R.drawable.lucide_wallet),Triple("watch","Наблюдение",R.drawable.lucide_eye),Triple("gainers","Рынок",R.drawable.lucide_chart))){
            val active=key==mode||(key=="gainers"&&mode=="losers")||(key=="portfolio"&&mode=="all")
            val v=button(name){navigate(key)};v.minHeight=dp(40);v.textSize=12f;v.maxLines=1
            val tint=if(active){if(dark)bg else Color.WHITE}else muted
            v.setTextColor(tint);fillButton(v,if(active)accent else Color.TRANSPARENT,19);textIcon(v,id,tint,15)
            if(resources.configuration.screenWidthDp<350){v.textSize=11f;v.setPadding(dp(3),dp(3),dp(3),dp(3))}
            weight(tabs,v)
        };wide(chrome,tabs,3)
        val status=store.prefs.getString("status","Нет котировок").orEmpty();val updated=store.prefs.getLong("updated",0)
        val line=horizontal();val statusLabel=label("",11,muted).apply{maxLines=2};statusText=statusLabel;weight(line,statusLabel)
        val progress=CircularProgressIndicator(themed()).apply{isIndeterminate=true;indicatorSize=dp(18);trackThickness=dp(2);setIndicatorColor(accent);visibility=View.INVISIBLE};statusProgress=progress;line.addView(progress,LinearLayout.LayoutParams(dp(18),dp(18)))
        wide(chrome,line,0)
        val pull=SwipeRefreshLayout(this).apply{setColorSchemeColors(accent);setProgressBackgroundColorSchemeColor(card)}
        val scroll=RecyclerView(this).apply{layoutManager=LinearLayoutManager(this@MainActivity);setBackgroundColor(Color.TRANSPARENT);isVerticalScrollBarEnabled=false;setPadding(dp(10),dp(4),dp(10),dp(8));clipToPadding=false;itemAnimator=null;setHasFixedSize(true);setItemViewCacheSize(6);recycledViewPool.setMaxRecycledViews(1,16)}
        root=vertical().apply{setBackgroundColor(Color.TRANSPARENT)}
        pull.addView(scroll,android.view.ViewGroup.LayoutParams(-1,-1));frame.addView(pull,LinearLayout.LayoutParams(-1,0,1f));setContentView(frame)
        swipe=pull;currentScroll=scroll;pull.setOnChildScrollUpCallback{_,_->scroll.canScrollVertically(-1)};pull.setOnRefreshListener{requestRefresh()};pull.isRefreshing=status=="Обновление…"
        animatePage=false // Avoid alpha compositing the entire scrolling surface.
        frame.setOnApplyWindowInsetsListener{v,i->if(android.os.Build.VERSION.SDK_INT>=30){val a=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());v.setPadding(a.left,a.top,a.right,a.bottom)}else{v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)};i}
        frame.requestApplyInsets();if(android.os.Build.VERSION.SDK_INT>=30)window.insetsController?.setSystemBarsAppearance(if(dark)0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        updateStatus();val scroll=currentScroll?:return
        root=vertical().apply{setBackgroundColor(Color.TRANSPARENT)}
        val assets=store.assets();val quotes=store.quotes().associateBy{it.symbol}
        if(mode in setOf("gainers","losers")){
            val row=horizontal();for((key,name,id) in listOf(Triple("gainers","Рост",R.drawable.lucide_up),Triple("losers","Падение",R.drawable.lucide_down))){val v=button(name){navigate(key)};val tint=if(key=="gainers")green else red;v.setTextColor(tint);textIcon(v,id,tint);fillButton(v,if(mode==key) (if(dark)color("#293E45") else color("#DAECE7")) else Color.TRANSPARENT);weight(row,v)};wide(root,row,4)
            wide(root,button("Движение моих акций"){signals()},2)
            wide(root,label("Топ-10 · рынок США (выборка Yahoo)",12,muted,true),4);val q=store.quotes(mode)
            if(q.isEmpty())wide(block(root),label("Нет данных. Обновите котировки.",15,muted))
            q.forEach{item->rows.add(StockRow(null,item,item.symbol,item.name,targetMarkers[item.symbol]))}
        }else{
            val list=assets.filter{mode=="all"||it.list==mode};val display=(if(mode=="all")list.distinctBy{it.symbol} else list).filter{filter.isBlank()||it.symbol.contains(filter,true)||it.name.contains(filter,true)}
            if(mode=="portfolio"){
                val summary=block(root);summary.addView(label("Стоимость портфеля",13,muted,true))
                val holdings=list.mapNotNull{a->val q=quotes[a.symbol]?:return@mapNotNull null;val n=a.shares?:return@mapNotNull null;if(q.currency.isBlank())return@mapNotNull null;Triple(a,q,n)}
                if(holdings.isEmpty())summary.addView(label("—",22,fg,true)) else holdings.groupBy{it.second.currency}.forEach{(cur,items)->val line=horizontal();weight(line,label("${Format.money(items.sumOf{it.second.price*it.third})} $cur",17,fg,true));val known=items.mapNotNull{Core.pnl(it.first,it.second)};val pnl=if(known.isEmpty())null else known.sum();line.addView(profitLabel(pnl,cur));summary.addView(line)}
                summary.addView(label("${list.size} позиций · оценено ${holdings.size}. Валюты не суммируются.",12,muted))
            }
            val actions=horizontal().apply{background=glass(20,180);setPadding(dp(9),0,dp(2),0)};weight(actions,label("${display.size}/${list.size}",12,muted,true));addIcon(actions,R.drawable.lucide_plus,"Добавить акцию"){search()};addIcon(actions,R.drawable.lucide_download,"Импорт"){importFile()};addIcon(actions,R.drawable.lucide_upload,"Экспорт"){exportFile()};addIcon(actions,if(filter.isBlank())R.drawable.lucide_search else R.drawable.lucide_check,"Фильтр списка"){listFilter()};addIcon(actions,R.drawable.lucide_sort,"Сортировка"){sortDialog()};wide(root,actions,4)
            if(display.isEmpty()&&list.isNotEmpty()){val empty=block(root);empty.addView(label("Ничего не найдено",16,fg,true));wide(empty,button("Сбросить фильтр"){filter="";render()})}
            if(list.isEmpty()){val empty=block(root);empty.addView(label("Список пока пуст",17,fg,true));empty.addView(label("Найдите компанию по названию или тикеру либо импортируйте файл.",14,muted));wide(empty,button("Найти акцию"){search()})}
            val order=when(sort){"name"->compareBy<Asset>{it.name.lowercase()};"up"->compareByDescending<Asset>{quotes[it.symbol]?.percent?:Double.NEGATIVE_INFINITY};"down"->compareBy<Asset>{quotes[it.symbol]?.percent?:Double.POSITIVE_INFINITY};"price"->compareByDescending<Asset>{quotes[it.symbol]?.price?:Double.NEGATIVE_INFINITY};else->compareBy<Asset>{it.symbol}};display.sortedWith(compareBy<Asset>{if(it.symbol==selected)0 else 1}.then(order).thenBy{it.symbol}).forEach{a->rows.add(StockRow(a,quotes[a.symbol],a.symbol,a.name,targetMarkers[a.symbol]))}
        }
        val match=pendingAlert
        pendingAlert=null
        val alertIndex=match?.let{target->rows.indexOfFirst{it.symbol==target}}?:-1
        if(match!=null&&alertIndex>=0){
            highlightedAlert=match;highlightStart=android.os.SystemClock.uptimeMillis()
            ui.removeCallbacks(expireHighlight);ui.postDelayed(expireHighlight,7200)
        }
        val signature=listOf(mode,filter,sort,assets.filter{it.list==mode||mode=="all"},if(mode=="portfolio") rows.map{listOf(it.symbol,it.quote?.price,it.quote?.currency)} else rows.isEmpty())
        if(reuse){liveAdapter?.submit(root,rows.toList(),signature)}else{
            liveAdapter=StockRowsAdapter(root,rows.toList(),signature);scroll.adapter=liveAdapter
            val manager=scroll.layoutManager as? LinearLayoutManager
            if(alertIndex>=0)manager?.scrollToPositionWithOffset(alertIndex+1,dp(8))
            else if(previousState!=null)manager?.onRestoreInstanceState(previousState)
        }
        if(match!=null&&alertIndex<0)ui.post{if(foreground&&!isFinishing&&!isDestroyed)openAsset(match)}
        renderedHeader=signature
        lastPrices=(quotes.values+store.quotes("gainers")+store.quotes("losers")).associate{it.symbol to it.price}
    }
    private inner class StockRowsAdapter(private var header:LinearLayout,private var data:List<StockRow>,private var signature:Any):RecyclerView.Adapter<StockRowsAdapter.Holder>(){
        private var generation=0
        private var pending:java.util.concurrent.Future<*>?=null
        private var previousNow=System.currentTimeMillis()
        private var previousInterval=store.prefs.getLong("interval",15)
        private val compactRows=compact
        fun submit(newHeader:LinearLayout,next:List<StockRow>,nextSignature:Any){
            val old=data
            val headerChanged=nextSignature!=signature
            val token=++generation
            pending?.cancel(true)
            val now=System.currentTimeMillis();val interval=store.prefs.getLong("interval",15)
            val oldNow=previousNow;val oldInterval=previousInterval
            pending=diffExecutor.submit{
                val diff=DiffUtil.calculateDiff(object:DiffUtil.Callback(){
                    override fun getOldListSize()=old.size+2
                    override fun getNewListSize()=next.size+2
                    override fun areItemsTheSame(o:Int,n:Int):Boolean{
                        if(o==0||n==0)return o==n
                        if(o==old.size+1||n==next.size+1)return o==old.size+1&&n==next.size+1
                        return old[o-1].symbol==next[n-1].symbol&&old[o-1].asset?.list==next[n-1].asset?.list
                    }
                    override fun areContentsTheSame(o:Int,n:Int):Boolean{
                        if(o==0)return !headerChanged
                        if(o==old.size+1)return true
                        val a=old[o-1];val b=next[n-1]
                        val x=a.quote;val y=b.quote
                        val same=if(x==null||y==null)x==y else x.price==y.price&&x.previous==y.previous&&x.currency==y.currency&&x.name==y.name&&
                            (compactRows||x.fetched==y.fetched&&x.history==y.history)&&Core.stale(x.fetched,oldNow,oldInterval)==Core.stale(y.fetched,now,interval)
                        return a.asset==b.asset&&a.name==b.name&&a.marker==b.marker&&same
                    }
                })
                ui.post{
                    if(token!=generation||liveAdapter!==this@StockRowsAdapter||isDestroyed)return@post
                    if(headerChanged)header=newHeader
                    data=next;signature=nextSignature;previousNow=now;previousInterval=interval
                    diff.dispatchUpdatesTo(this@StockRowsAdapter)
                }
            }
        }
        inner class Holder(val container:FrameLayout,val stock:StockCard?=null):RecyclerView.ViewHolder(container)
        override fun getItemCount()=data.size+2
        override fun getItemViewType(position:Int)=when(position){0->0;data.size+1->2;else->1}
        private fun current(holder:Holder):StockRow?=data.getOrNull(holder.bindingAdapterPosition-1)
        private fun edit(row:StockRow){editAsset(row.asset?:Asset(row.symbol,row.name,"watch"))}
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int):Holder{
            val frame=FrameLayout(this@MainActivity).apply{layoutParams=RecyclerView.LayoutParams(-1,-2)}
            if(viewType!=1)return Holder(frame)
            val stock=StockCard()
            val holder=Holder(frame,stock)
            frame.addView(stock.view,FrameLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4)})
            stock.view.setOnClickListener{current(holder)?.let{row->showQuote(row.asset,row.quote,row.symbol,row.name){edit(row)}}}
            stock.action.setOnClickListener{current(holder)?.let(::edit)}
            return holder
        }
        fun rebindHighlight(symbol:String?){
            val index=data.indexOfFirst{it.symbol==symbol}
            if(index>=0)notifyItemChanged(index+1)
        }
        override fun onViewRecycled(holder:Holder){holder.stock?.clearHighlight();super.onViewRecycled(holder)}
        override fun onViewDetachedFromWindow(holder:Holder){holder.stock?.stopPulse();super.onViewDetachedFromWindow(holder)}
        override fun onBindViewHolder(holder:Holder,position:Int){
            holder.stock?.let{it.bind(data[position-1]);return}
            val child=if(position==0)header else label("Yahoo Finance · возможна задержка",10,muted).apply{setPadding(dp(4),dp(8),dp(4),dp(8))}
            if(holder.container.childCount==1&&holder.container.getChildAt(0)===child)return
            holder.container.removeAllViews()
            (child.parent as? ViewGroup)?.removeView(child);holder.container.addView(child,FrameLayout.LayoutParams(-1,-2))
        }
    }
    // A holder owns its views for its entire lifetime; rebinding never recreates the card.
    private inner class StockCard{
        val view=vertical().apply{setPadding(dp(10),dp(5),dp(6),dp(5));isClickable=true;isFocusable=true}
        private val row=horizontal()
        private val left=vertical()
        private fun single(size:Int,tint:Int,bold:Boolean=false)=label("",size,tint,bold).apply{includeFontPadding=false;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        private val ticker=single(15,fg,true)
        private val targetTint=PriceTargetIcon.tint(dark)
        private val targetMark=ImageView(this@MainActivity).apply{
            scaleType=ImageView.ScaleType.CENTER
            imageTintList=ColorStateList.valueOf(targetTint)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
            visibility=View.INVISIBLE
            background=GradientDrawable().apply{
                shape=GradientDrawable.OVAL
                setColor(Color.argb(if(dark)38 else 26,Color.red(targetTint),Color.green(targetTint),Color.blue(targetTint)))
                setStroke(dp(1).coerceAtLeast(1),Color.argb(175,Color.red(targetTint),Color.green(targetTint),Color.blue(targetTint)))
            }
        }
        private val company=single(11,muted).apply{maxLines=if(compact)1 else 2}
        private val purchaseRow=horizontal()
        private val quantity=single(11,muted)
        private val purchaseIcon=ImageView(this@MainActivity).apply{scaleType=ImageView.ScaleType.CENTER_INSIDE;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
        private val purchase=single(11,green,true).apply{setAutoSizeTextTypeUniformWithConfiguration(9,11,1,android.util.TypedValue.COMPLEX_UNIT_SP)}
        private var targetIconRes=0
        private val trend=ImageView(this@MainActivity).apply{scaleType=ImageView.ScaleType.CENTER_INSIDE}
        private val right=vertical().apply{gravity=Gravity.END}
        private val price=single(15,fg,true).apply{gravity=Gravity.END}
        private val movement=single(12,muted,true).apply{gravity=Gravity.END}
        private val pnl=single(12,muted,true).apply{gravity=Gravity.END;compoundDrawablePadding=dp(3)}
        val action=ImageButton(this@MainActivity).apply{
            background=clearRipple();scaleType=ImageView.ScaleType.CENTER_INSIDE;setPadding(dp(14),dp(14),dp(14),dp(14));isFocusable=true
        }
        private val graphArea=vertical()
        private val info=single(10,muted)
        private val badge=single(10,muted).apply{text="В виджете";textIcon(this,R.drawable.lucide_monitor,muted,12)}
        private var lastDirection=Int.MIN_VALUE
        private var lastPurchaseTint=Int.MIN_VALUE
        private var lastPnlTint=Int.MIN_VALUE
        private var lastAction=0
        private var lastGraph:Pair<List<Double>,Int>?=null
        init{
            left.addView(ticker,LinearLayout.LayoutParams(-1,-2));left.addView(company)
            purchaseRow.addView(quantity)
            purchaseRow.addView(purchaseIcon,LinearLayout.LayoutParams(dp(14),dp(13)).apply{marginStart=dp(4);marginEnd=dp(2)})
            purchaseRow.addView(purchase,LinearLayout.LayoutParams(0,-2,1f));left.addView(purchaseRow,LinearLayout.LayoutParams(-1,-2))
            weight(row,left)
            row.addView(targetMark,LinearLayout.LayoutParams(dp(22),dp(22)).apply{marginStart=dp(4);marginEnd=dp(8)})
            row.addView(trend,LinearLayout.LayoutParams(dp(if(resources.configuration.screenWidthDp>=360)36 else 28),dp(24)).apply{marginStart=dp(3);marginEnd=dp(4)})
            for(v in listOf(price,movement,pnl))right.addView(v,LinearLayout.LayoutParams(-2,-2).apply{gravity=Gravity.END})
            row.addView(right,LinearLayout.LayoutParams(-2,-2).apply{marginStart=dp(4)})
            row.addView(action,LinearLayout.LayoutParams(dp(44),dp(44)))
            view.addView(row);view.addView(graphArea);view.addView(info);view.addView(badge)
        }
        private fun visible(v:View,show:Boolean){val target=if(show)View.VISIBLE else View.GONE;if(v.visibility!=target)v.visibility=target}
        private fun text(v:TextView,value:String){if(v.text.toString()!=value)v.text=value}
        private fun desc(v:View,value:String){if(v.contentDescription!=value)v.contentDescription=value}
        private fun tint(v:TextView,color:Int){if(v.currentTextColor!=color)v.setTextColor(color)}
        private var pulse:android.animation.ValueAnimator?=null
        private var markedAt=-1L
        fun stopPulse(){pulse?.cancel();pulse=null}
        fun clearHighlight(){
            stopPulse();view.foreground=null;ticker.contentDescription=null;markedAt=-1
        }
        private fun showAlert(symbol:String){
            if(highlightedAlert!=symbol){if(markedAt>=0)clearHighlight();return}
            if(markedAt==highlightStart)return
            clearHighlight()
            markedAt=highlightStart
            ticker.contentDescription="Из уведомления: $symbol"
            val overlay=GradientDrawable().apply{cornerRadius=dp(12).toFloat()}
            fun applyPulse(f:Float){
                fun withAlpha(alpha:Int)=Color.argb(alpha,Color.red(accent),Color.green(accent),Color.blue(accent))
                overlay.setColor(withAlpha(22+(f*28).toInt()))
                overlay.setStroke(dp(2).coerceAtLeast(1),withAlpha(174+(f*81).toInt()))
            }
            applyPulse(0f);view.foreground=overlay
            if(!android.animation.ValueAnimator.areAnimatorsEnabled()||android.os.SystemClock.uptimeMillis()-highlightStart>2200)return
            pulse=android.animation.ValueAnimator.ofFloat(0f,1f,0f).apply{
                duration=650L;repeatCount=1
                addUpdateListener{applyPulse(it.animatedValue as Float)}
                start()
            }
        }
        fun bind(item:StockRow){
            val a=item.asset;val q=item.quote;val symbol=item.symbol
            showAlert(symbol)
            val marker=item.marker
            val markerVisibility=if(marker==null)View.INVISIBLE else View.VISIBLE
            if(targetMark.visibility!=markerVisibility)targetMark.visibility=markerVisibility
            val iconRes=marker?.let{PriceTargetIcon.res(it.direction)}?:0
            if(targetIconRes!=iconRes){
                targetIconRes=iconRes
                targetMark.setImageResource(iconRes)
            }
            if(marker!=null){
                val value=(Format.money(marker.level)+" "+marker.currency).trim()
                desc(targetMark,"Цель $symbol: ${marker.directionLabel}, $value")
            }else{
                targetMark.contentDescription=null
            }
            val percent=q?.percent;val color=changeColor(percent)
            val direction=when{percent==null->2;percent>0->1;percent<0->-1;else->0}
            if(direction!=lastDirection){
                lastDirection=direction
                fun tinted(base:Int):Int{
                    if(direction==0||direction==2)return base
                    val f=if(dark)0.10 else 0.065
                    fun mix(x:Int,y:Int)=(x*(1-f)+y*f).toInt()
                    return Color.rgb(mix(Color.red(base),Color.red(color)),mix(Color.green(base),Color.green(color)),mix(Color.blue(base),Color.blue(color)))
                }
                val panel=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(tinted(if(dark)this@MainActivity.color("#263746") else Color.WHITE),tinted(if(dark)card else this@MainActivity.color("#EAF0F5")))).apply{
                    cornerRadius=dp(12).toFloat();setStroke(dp(1).coerceAtLeast(1),Color.argb(if(dark)55 else 40,Color.red(color),Color.green(color),Color.blue(color)))
                }
                view.background=RippleDrawable(ColorStateList.valueOf(if(dark)0x2461D9AD else 0x19087F69),panel,shape(Color.WHITE,12))
                trend.setImageDrawable(glyph(when(direction){1->R.drawable.trend_up_compact;-1->R.drawable.trend_down_compact;else->R.drawable.lucide_minus},color,22))
                desc(trend,when(direction){1->"Тренд: рост";-1->"Тренд: падение";2->"Тренд: нет данных";else->"Тренд: без изменений"})
            }
            text(ticker,symbol);text(company,item.name.ifBlank{q?.name.orEmpty()}.ifBlank{symbol})
            val currency=q?.currency?.ifBlank{a?.currency.orEmpty()}?:a?.currency.orEmpty()
            text(price,(Format.money(q?.price)+" "+currency).trim());tint(price,if(direction==2||direction==0)fg else color)
            text(movement,Format.change(percent));tint(movement,color)
            val portfolio=a?.list=="portfolio"
            visible(purchaseRow,portfolio);visible(pnl,portfolio)
            if(portfolio&&a!=null){
                val count=a.shares?.let{if(it%1.0==0.0)it.toLong().toString() else it.toString()}?:"—"
                text(quantity,"$count шт.");text(purchase,SearchPolicy.purchase(a,q?.currency.orEmpty()))
                val pc=if(a.cost==null)muted else green
                if(lastPurchaseTint!=pc){lastPurchaseTint=pc;purchaseIcon.setImageDrawable(glyph(R.drawable.lucide_purchase,pc,12));tint(purchase,pc)}
                desc(purchase,"Количество: $count; цена покупки: ${Format.money(a.cost)} ${a.currency.ifBlank{q?.currency.orEmpty()}}")
                val value=q?.let{Core.pnl(a,it)};val pt=changeColor(value)
                val amount=(if(value!=null&&value>0)"+"+Format.money(value) else Format.money(value))+" "+q?.currency.orEmpty()
                text(pnl,amount.trim());desc(pnl,"Прибыль/убыток: "+amount.trim())
                if(pt!=lastPnlTint){lastPnlTint=pt;tint(pnl,pt);textIcon(pnl,R.drawable.lucide_profit,pt,13);pnl.compoundDrawablePadding=dp(3)}
            }
            val icon=if(a==null)R.drawable.lucide_plus else R.drawable.lucide_pencil
            if(lastAction!=icon){lastAction=icon;action.setImageDrawable(glyph(icon,accent,15))}
            desc(action,if(a==null)"Добавить $symbol" else "Редактировать $symbol")
            val stale=q!=null&&Core.stale(q.fetched,System.currentTimeMillis(),store.prefs.getLong("interval",15))
            val graph=if(!compact&&q!=null&&q.history.size>1)q.history to color else null
            if(graph!=lastGraph){lastGraph=graph;graphArea.removeAllViews();if(graph!=null)graphArea.addView(Spark(this@MainActivity,graph.first,graph.second),LinearLayout.LayoutParams(-1,dp(38)).apply{topMargin=dp(3)})}
            visible(graphArea,graph!=null)
            visible(info,!compact||stale||q==null)
            text(info,if(q==null)"Нет котировки" else if(compact)"Устаревшие данные" else "Данные: ${Format.date(q.fetched)}"+(if(stale)" · устарели" else ""))
            visible(badge,a?.widget==true&&!compact)
        }
    }
    private fun showQuote(a:Asset?,q:Quote?,symbol:String,name:String,edit:()->Unit){
        val(d,c)=modal(symbol)
        wide(c,label(name.ifBlank{q?.name.orEmpty()}.ifBlank{symbol},13,muted),4)
        val top=horizontal();weight(top,label("${Format.money(q?.price)} ${q?.currency?:a?.currency.orEmpty()}",25,fg,true))
        val move=label(Format.change(q?.percent),14,changeColor(q?.percent),true)
        textIcon(move,when{q?.percent==null||q.percent==0.0->R.drawable.lucide_minus;q.percent!!>0->R.drawable.lucide_up;else->R.drawable.lucide_down},changeColor(q?.percent));top.addView(move);wide(c,top,8)
        val periods=HistoryPeriod.entries
        val periodRow=horizontal()
        val periodButtons=linkedMapOf<HistoryPeriod,MaterialButton>()
        val graphArea=vertical()
        var active=HistoryPeriod.MONTH
        var generation=0
        var pending:Runnable?=null
        var request:java.util.concurrent.Future<*>?=null
        fun highlight(){
            periodButtons.forEach{(period,btn)->
                val selected=period==active
                btn.isSelected=selected
                fillButton(btn,if(selected)accent else if(dark)color("#243547") else color("#E8F0F2"),10)
                btn.setTextColor(if(selected){if(dark)bg else Color.WHITE}else fg)
            }
        }
        fun display(history:PriceHistory){
            graphArea.removeAllViews()
            val points=history.points
            val prices=points.map{it.price}
            val currency=history.currency.ifBlank{q?.currency.orEmpty()}
            val change=history.percent
            val headline=horizontal()
            weight(headline,label(history.period.title+" · изменение",11,muted))
            headline.addView(label(Format.change(change),13,changeColor(change),true));wide(graphArea,headline,4)
            val readout=label("${history.date(points.lastIndex)} · ${Format.money(prices.last())} $currency",13,fg,true)
            wide(graphArea,readout,2)
            if(points.size>1){
                val spark=Spark(this,prices,changeColor(change)){index,value->readout.text="${history.date(index)} · ${Format.money(value)} $currency"}
                spark.contentDescription="График цены за период ${history.period.title}"
                graphArea.addView(spark,LinearLayout.LayoutParams(-1,dp(170)).apply{bottomMargin=dp(4)})
                val dates=horizontal();weight(dates,label(history.date(0),10,muted));dates.addView(label(history.date(points.lastIndex),10,muted));wide(graphArea,dates,4)
            }else wide(graphArea,label("За период доступна одна котировка",12,muted),4)
            val bounds=horizontal();weight(bounds,label("Мин. ${Format.money(prices.minOrNull())}",11,muted));bounds.addView(label("Макс. ${Format.money(prices.maxOrNull())}",11,muted));wide(graphArea,bounds,6)
            if(history.period==HistoryPeriod.DAY)wide(graphArea,label("Время торговой площадки",10,muted),4)
            if(history.period==HistoryPeriod.ALL)wide(graphArea,label("Месячные котировки · вся доступная история",10,muted),4)
        }
        fun load(period:HistoryPeriod){
            active=period;highlight()
            val token=++generation
            pending?.let{ui.removeCallbacks(it)};request?.cancel(true)
            graphArea.removeAllViews()
            wide(graphArea,label("Загрузка истории…",13,muted).apply{gravity=Gravity.CENTER;minHeight=dp(120)},4)
            val job=Runnable{
                request=net.submit{
                    val result=runCatching{Market.history(symbol,period)}
                    ui.post{
                        if(!d.isShowing||token!=generation)return@post
                        result.onSuccess{display(it)}.onFailure{
                            graphArea.removeAllViews()
                            val message=if(it is RateLimitException)"Лимит источника. Попробуйте позже." else "История недоступна"
                            wide(graphArea,label(message,12,muted).apply{gravity=Gravity.CENTER;minHeight=dp(56)},4)
                            wide(graphArea,button("Повторить"){load(period)},4)
                        }
                    }
                }
            }
            pending=job;ui.postDelayed(job,180)
        }
        periods.forEach{period->
            val btn=button(period.title){load(period)}.apply{textSize=10.5f;maxLines=1;setPadding(dp(2),0,dp(2),0);contentDescription="Период: ${period.title}"}
            periodButtons[period]=btn
            periodRow.addView(btn,LinearLayout.LayoutParams(0,dp(40),if(period==HistoryPeriod.ALL)1.3f else 1f).apply{if(periodRow.childCount>0)marginStart=dp(3)})
        }
        wide(c,periodRow,8);wide(c,graphArea,4)
        d.setOnDismissListener{generation++;pending?.let{ui.removeCallbacks(it)};request?.cancel(true)}
        load(active)
        if(a?.list=="portfolio"){wide(c,profitLabel(q?.let{Core.pnl(a,it)},q?.currency.orEmpty(),14),4)}
        wide(c,label("Котировка: ${Format.date(q?.time?:0L)} · Yahoo Finance",11,muted),8)
        val back={showQuote(a,q,symbol,name,edit)}
        val target=targetBook.find(symbol)
        val goalText=target?.let{"Цель: ${Format.money(it.level)} ${it.currency}"}?:"Задать ценовую цель"
        val goal=button(goalText){targetEditor(symbol,q,back)};textIcon(goal,R.drawable.lucide_bell);wide(c,goal,3)
        val extras=horizontal()
        weight(extras,button("Анализ"){analysis(symbol,back)}.apply{textSize=12f})
        weight(extras,button("Отчётность и новости"){company(symbol,back)}.apply{textSize=12f})
        wide(c,extras,4)
        val action=button(if(a==null)"Добавить акцию" else "Редактировать"){d.dismiss();edit()};textIcon(action,if(a==null)R.drawable.lucide_plus else R.drawable.lucide_pencil);wide(c,action,0)
    }
    private fun openAsset(symbol:String){
        val a=store.assets().firstOrNull{it.symbol==symbol}
        val q=store.quotes().firstOrNull{it.symbol==symbol}
            ?:store.quotes("gainers").firstOrNull{it.symbol==symbol}
            ?:store.quotes("losers").firstOrNull{it.symbol==symbol}
        showQuote(a,q,symbol,a?.name.orEmpty()){editAsset(a?:Asset(symbol,q?.name.orEmpty()))}
    }

    private fun targets(){
        val(_,c)=modal("Уведомления")
        val quotes=store.quotes().associateBy{it.symbol}
        val goals=targetBook.all()
        val hits=targetBook.history()
        wide(c,label("Ценовые цели",15,fg,true),5)
        if(goals.isEmpty())wide(c,label("Откройте карточку акции и задайте цель.",13,muted),8)
        if(!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()){
            wide(c,button("Включить уведомления Android"){
                if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),302)
                else startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName))
            },4)
        }
        fun goalRows(limit:Int){
            goals.take(limit).forEach{t->
                val arrow=when{t.direction<0->"↓";t.direction>0->"↑";else->"·"}
                val q=quotes[t.symbol]?.takeIf{it.price>0&&it.currency==t.currency}
                val delta=q?.let{Format.change((t.level/it.price-1)*100)}?.let{" ($it)"}.orEmpty()
                val status=when{t.direction==0->"ждём новой цены";t.reached->"достигнута";q!=null->"сейчас ${Format.money(q.price)}$delta";else->"нет свежей цены"}
                wide(c,button("${t.symbol}  $arrow ${Format.money(t.level)} ${t.currency} · $status"){openAsset(t.symbol)}.apply{textSize=12f},1)
            }
        }
        fun historyRows(){
            wide(c,label("История срабатываний",15,fg,true),6)
            if(hits.isEmpty())wide(c,label("Пока нет срабатываний.",13,muted),5)
            hits.forEach{h->
                val arrow=if(h.direction<0)"↓" else "↑"
                wide(c,button("${h.symbol} $arrow ${Format.money(h.price)} ${h.currency} · ${Format.date(h.at)}"){openAsset(h.symbol)}.apply{textSize=12f},1)
            }
        }
        goalRows(20)
        if(goals.size>20)wide(c,button("Все цели (${goals.size})"){val(_,all)=modal("Все цели");goals.forEach{t->wide(all,button("${t.symbol} · ${Format.money(t.level)} ${t.currency}"){openAsset(t.symbol)},1)}},3)
        historyRows()
    }

    private fun targetEditor(symbol:String,reference:Quote?,back:()->Unit){
        val(d,c)=modal("$symbol · ценовая цель")
        val current=targetBook.find(symbol)
        val q=reference?.takeIf{it.currency.isNotBlank()}
        wide(c,label(if(q==null)"Направление определится после первой новой котировки." else "Сейчас: ${Format.money(q.price)} ${q.currency}. Цель ниже — сигнал при падении, выше — при росте.",13,muted),8)
        val input=field("Цена цели",current?.level?.toString().orEmpty(),true)
        wide(c,input,4)
        val actions=horizontal()
        val backButton=button("Назад"){d.dismiss();back()}
        secondaryAction(backButton,R.drawable.lucide_close);sheetAction(actions,backButton)
        if(current!=null){
            val remove=button("Снять"){if(targetBook.set(symbol,null,null))StockWidget.refreshRows(this);d.dismiss();back()}
            remove.contentDescription="Снять цель";warningAction(remove,R.drawable.lucide_minus);sheetAction(actions,remove)
        }
        val save=button("Сохранить"){
            val level=Core.number(input.text?.toString())?.takeIf{it>0}
            if(level==null){input.error="Введите цену больше нуля";return@button}
            if(!targetBook.set(symbol,level,q)){input.error="Лимит: 300 целей";return@button}
            StockWidget.refreshRows(this)
            d.dismiss();back()
            if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),302)
        }
        save.contentDescription="Сохранить цель";primaryAction(save);sheetAction(actions,save,1.22f)
        wide(c,actions,2)
    }

    private fun analysis(symbol:String,back:()->Unit){
        val(d,c)=modal("$symbol · анализ")
        val body=vertical()
        wide(c,body,3);wide(c,button("Назад"){d.dismiss();back()},4)
        fun display(h:PriceHistory){
            body.removeAllViews()
            val m=StockAnalysis.analyze(h)
            wide(body,label("Завершённых дневных сессий: ${m.samples}. Текущая сессия исключена.",12,muted),6)
            fun line(name:String,value:String)=wide(body,label("$name · $value",14,fg),4)
            fun price(v:Double?)=v?.let{Format.money(it)}?:"—"
            line("Средние 20 / 50 / 200",listOf(m.sma20,m.sma50,m.sma200).joinToString(" / "){price(it)})
            line("Изменение 20 / 60",listOf(m.momentum20,m.momentum60).joinToString(" / "){Format.change(it)})
            line("RSI 14",price(m.rsi));line("MACD / сигнальная","${price(m.macd)} / ${price(m.signal)}")
            line("Волатильность / просадка","${Format.change(m.volatility)} / ${Format.change(m.drawdown)}")
            line("Диапазон закрытий за 20 сессий","${price(m.support)} – ${price(m.resistance)} ${h.currency}")
            val b=StockAnalysis.backtest(h)
            if(b!=null){
                wide(body,label("Исторический тест: пробой 20 / выход 10",15,fg,true),6)
                line("Период", "${b.from} – ${b.to}")
                line("Правило / держать","${Format.change(b.strategy)} / ${Format.change(b.hold)}")
                line("Просадка / закрытые сделки","${Format.change(b.drawdown)} / ${b.trades} (прибыльных: ${b.wins})")
                wide(body,label("Условное исполнение на следующем закрытии, издержки 0,2% на операцию. Не прогноз.",11,muted),6)
            }
        }
        Market.cachedDailyHistory(symbol)?.let{display(it);return}
        wide(body,label("Загрузка дневной истории…",13,muted),8)
        val request=net.submit{
            val result=runCatching{Market.history(symbol,HistoryPeriod.YEAR)}
            ui.post{if(d.isShowing)result.onSuccess(::display).onFailure{
                body.removeAllViews();wide(body,label("Дневная история сейчас недоступна.",13,muted),8)
                wide(body,button("Повторить"){analysis(symbol,back)},4)
            }}
        }
        d.setOnDismissListener{request.cancel(true)}
    }

    private fun company(symbol:String,back:()->Unit){
        val(d,c)=modal("$symbol · отчётность и новости")
        val body=vertical();wide(c,body,3);wide(c,button("Назад"){d.dismiss();back()},4)
        wide(body,label("Загрузка данных компании…",13,muted),8)
        val request=net.submit{
            val result=runCatching{Market.research(symbol)}
            ui.post{
                if(!d.isShowing)return@post
                body.removeAllViews()
                result.onSuccess{r->
                    fun metric(key:String,title:String,currency:String="",factor:Double=1.0){
                        r.measures[key]?.let{wide(body,label("$title · ${Format.money(it*factor)}$currency",13,fg),3)}
                    }
                    val cur=r.priceCurrency.takeIf{it.isNotBlank()}?.let{" $it"}.orEmpty()
                    val fin=r.financialCurrency.takeIf{it.isNotBlank()}?.let{" $it"}.orEmpty()
                    wide(body,label("Дата отчёта: ${r.earnings.joinToString(" – ").ifBlank{"нет данных"}}",13,fg),4)
                    metric("targetMeanPrice","Средняя оценка аналитиков",cur)
                    metric("targetLowPrice","Нижняя оценка",cur);metric("targetHighPrice","Верхняя оценка",cur)
                    metric("numberOfAnalystOpinions","Число оценок")
                    metric("totalRevenue","Выручка",fin);metric("totalCash","Денежные средства",fin);metric("totalDebt","Долг",fin);metric("freeCashflow","Свободный денежный поток",fin)
                    metric("revenueGrowth","Рост выручки","%",100.0);metric("earningsGrowth","Рост прибыли","%",100.0)
                    metric("profitMargins","Маржа","%",100.0);metric("debtToEquity","Долг / капитал","%")
                    r.warnings.forEach{wide(body,label(it,12,muted),3)}
                    wide(body,label("Новости · Yahoo Finance",15,fg,true),5)
                    if(r.news.isEmpty())wide(body,label("Нет доступных новостей по этому тикеру.",12,muted),5)
                    r.news.forEach{n->
                        wide(body,button(n.title){runCatching{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(n.url)))}.onFailure{
                            Toast.makeText(this,"Не удалось открыть ссылку",Toast.LENGTH_SHORT).show()
                        }}.apply{textSize=12f;maxLines=3},2)
                        wide(body,label("${n.publisher} · ${Format.date(n.published)}",11,muted),4)
                    }
                }.onFailure{wide(body,label("Данные компании сейчас недоступны.",13,muted),6);wide(body,button("Повторить"){company(symbol,back)},4)}
            }
        }
        d.setOnDismissListener{request.cancel(true)}
    }

    private fun signals(){
        val(_,c)=modal("Движение ваших акций")
        val limit=store.prefs.getInt("alert_threshold",10).coerceIn(1,100)
        val symbols=store.assets().map{it.symbol}.toSet()
        val listed=store.quotes().filter{q->
            val p=q.percent
            q.symbol in symbols&&p!=null&&kotlin.math.abs(p)>=limit&&System.currentTimeMillis()-q.time in 0..5*86_400_000L
        }.sortedByDescending{kotlin.math.abs(it.percent?:0.0)}
        wide(c,label("Отклонение от предыдущего закрытия: от $limit%. Портфель и наблюдение.",12,muted),6)
        if(listed.isEmpty())wide(c,label("Пока нет котировок с движением на $limit% и больше.",13,muted),6)
        listed.take(40).forEach{q->wide(c,button("${q.symbol} · ${Format.change(q.percent)} · ${Format.date(q.time)}"){openAsset(q.symbol)},1)}
    }

    private fun listFilter(){val(d,c)=modal("Фильтр акций");val input=field("Название или тикер",filter);wide(c,input);wide(c,button("Применить"){filter=input.text.toString().trim();d.dismiss();render()});wide(c,button("Сбросить"){filter="";d.dismiss();render()})}
    private fun sortDialog(){val(d,c)=modal("Сортировка");for((key,name) in listOf("ticker" to "Тикер А–Я","name" to "Название А–Я","up" to "Рост: сначала лидеры","down" to "Падение: сначала лидеры","price" to "Цена: по убыванию"))wide(c,button((if(sort==key)"✓ " else "")+name){sort=key;d.dismiss();render()})}
    private fun modal(title:String):Pair<Dialog,LinearLayout>{dialog?.dismiss();val d=BottomSheetDialog(themed());dialog=d;val scroll=ScrollView(this);val content=vertical().apply{background=glass(24,255);setPadding(dp(14),dp(12),dp(14),dp(10))};scroll.addView(content);val head=horizontal();weight(head,label(title,19,fg,true));addIcon(head,R.drawable.lucide_close,"Закрыть"){d.dismiss()};wide(content,head,4);d.setContentView(scroll);d.show();d.behavior.state=com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED;d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);return d to content}
    private fun field(hint:String,value:String="",numeric:Boolean=false)=TextInputEditText(themed()).apply{this.hint=hint;setText(value);setTextColor(fg);setHintTextColor(muted);textSize=14f;setSingleLine(true);if(numeric)inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL;}
    private fun search(){
        val(d,c)=modal("Найти акцию")
        val input=field("Название или тикер");wide(c,input,4)
        val status=label("Введите название компании или тикер",12,muted);wide(c,status,4)
        val results=vertical();wide(c,results,4)
        val saved=store.quotes().associateBy{it.symbol}
        val assets=store.assets()
        val displayed=linkedMapOf<String,Quote>()
        displayed.putAll(saved)
        var generation=0
        var pending:Runnable?=null
        var request:java.util.concurrent.Future<*>?=null
        val targetList=if(mode=="portfolio")"portfolio" else "watch"
        data class ResultViews(val price:TextView,val change:TextView,val trend:ImageView)
        val views=linkedMapOf<String,ResultViews>()
        fun update(hitSymbol:String,q:Quote?){
            val row=views[hitSymbol]?:return
            val percent=q?.percent;val tint=changeColor(percent)
            val stale=q!=null&&Core.stale(q.fetched,System.currentTimeMillis(),store.prefs.getLong("interval",15))
            row.price.text=if(q==null)"—" else (if(stale)"~ " else "")+Format.money(q.price)+" "+q.currency
            row.price.setTextColor(if(percent==null||percent==0.0)fg else tint)
            row.change.text=if(q==null)"Нет цены" else Format.change(percent)
            row.change.setTextColor(tint)
            row.trend.setImageDrawable(glyph(when{percent==null||percent==0.0->R.drawable.lucide_minus;percent>0->R.drawable.trend_up_compact;else->R.drawable.trend_down_compact},tint,18))
            row.trend.contentDescription=when{percent==null->"Тренд неизвестен";percent>0->"Рост";percent<0->"Падение";else->"Без изменений"}
        }
        fun open(hit:SearchHit){
            val quote=displayed[hit.symbol]
            d.dismiss()
            editAsset(Asset(hit.symbol,hit.name,targetList,currency=quote?.currency.orEmpty()))
        }
        fun renderHits(hits:List<SearchHit>){
            results.removeAllViews();views.clear()
            for(hit in hits){
                val row=horizontal().apply{background=ripple(card,12);setPadding(dp(10),dp(6),dp(8),dp(6));minimumHeight=dp(48)}
                val left=vertical()
                val heading=horizontal()
                heading.addView(label(hit.symbol,14,fg,true).apply{maxLines=1;includeFontPadding=false})
                if(hit.exchange.isNotBlank())weight(heading,label(hit.exchange,10,muted).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false})
                left.addView(heading)
                left.addView(label(hit.name.ifBlank{hit.symbol},11,muted).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false})
                weight(row,left)
                val trend=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_INSIDE}
                row.addView(trend,LinearLayout.LayoutParams(dp(26),dp(24)).apply{marginStart=dp(3);marginEnd=dp(3)})
                val right=vertical().apply{gravity=Gravity.END}
                val price=label("—",14,fg,true).apply{gravity=Gravity.END;maxLines=1;includeFontPadding=false}
                val movement=label("Нет цены",11,muted,true).apply{gravity=Gravity.END;maxLines=1;includeFontPadding=false}
                right.addView(price);right.addView(movement)
                row.addView(right,LinearLayout.LayoutParams(-2,-2))
                views[hit.symbol]=ResultViews(price,movement,trend)
                SearchPolicy.newest(displayed[hit.symbol],hit.quote)?.let{displayed[hit.symbol]=it}
                update(hit.symbol,displayed[hit.symbol])
                row.isClickable=true;row.setOnClickListener{open(hit)}
                wide(results,row,4)
            }
        }
        fun manual(){
            val sym=Core.symbol(input.text.toString())
            if(sym==null){input.error="Введите корректный тикер";return}
            d.dismiss();editAsset(Asset(sym,list=targetList,currency=displayed[sym]?.currency.orEmpty()))
        }
        val footer=horizontal()
        val manualButton=button("Добавить вручную"){manual()};textIcon(manualButton,R.drawable.lucide_plus,accent,14);weight(footer,manualButton,1.5f)
        weight(footer,button("Закрыть"){d.dismiss()});wide(c,footer,0)
        input.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                val query=s.toString().trim();val token=++generation
                pending?.let{ui.removeCallbacks(it)};request?.cancel(true)
                results.removeAllViews();views.clear()
                if(query.length<2){status.text="Введите не менее двух символов";return}
                val local=SearchPolicy.local(assets,query,saved);renderHits(local)
                status.text="Поиск…"
                val job=Runnable{
                    request=net.submit{
                        val result=runCatching{Market.search(query)}
                        val hits=SearchPolicy.rank((result.getOrNull().orEmpty()+local),query)
                        ui.post{
                            if(token==generation&&d.isShowing){
                                renderHits(hits)
                                status.text=when{hits.isEmpty()&&result.isFailure->"Поиск недоступен. Можно добавить тикер вручную.";hits.isEmpty()->"Ничего не найдено";result.isFailure->"Локальные результаты";else->"Найдено: ${hits.size} · получение котировок…"}
                            }
                        }
                        if(Thread.currentThread().isInterrupted||hits.isEmpty())return@submit
                        Market.searchQuotes(hits,saved){quote->ui.post{
                            if(token==generation&&d.isShowing){SearchPolicy.newest(displayed[quote.symbol],quote)?.let{displayed[quote.symbol]=it};update(quote.symbol,displayed[quote.symbol])}
                        }}
                        ui.post{if(token==generation&&d.isShowing)status.text="Найдено: ${hits.size} · котировок: ${hits.count{displayed[it.symbol]!=null}}"}
                    }
                }
                pending=job;ui.postDelayed(job,500)
            }
            override fun afterTextChanged(e:Editable?){}
        })
        d.setOnDismissListener{generation++;pending?.let{ui.removeCallbacks(it)};request?.cancel(true)}
    }
    private fun editAsset(a:Asset){val existing=store.assets().firstOrNull{it.symbol==a.symbol&&it.list==a.list};val item=existing?:a;val(d,c)=modal(item.symbol);val name=field("Название",item.name);wide(c,name);val kinds=listOf("portfolio","watch");val group=RadioGroup(this).apply{orientation=RadioGroup.HORIZONTAL};for((i,t) in listOf("Портфель","Наблюдение").withIndex())group.addView(RadioButton(this).apply{id=100+i;text=t;setTextColor(fg);buttonTintList=ColorStateList.valueOf(accent)});group.check(100+kinds.indexOf(item.list).coerceAtLeast(0));wide(c,group);val shares=field("Количество акций",item.shares?.toString().orEmpty(),true);val cost=field("Цена покупки за акцию",item.cost?.toString().orEmpty(),true);wide(c,shares);wide(c,cost);val currency=field("Валюта покупки (USD, DKK, EUR)",item.currency);wide(c,currency);c.addView(label("Цена покупки в валюте котировки.",12,muted));val show=MaterialSwitch(themed()).apply{text="Показывать в виджете";setTextColor(fg);isChecked=item.widget;buttonTint();minHeight=dp(44)};wide(c,show,4);wide(c,label("В режиме «Отмеченные» видны только выбранные акции.",11,muted),12)
        val actions=horizontal();val save=button("Сохранить"){val n=Core.number(shares.text.toString());val b=Core.number(cost.text.toString());if(!shares.text.isNullOrBlank()&&n==null){shares.error="Некорректное число";return@button};if(!cost.text.isNullOrBlank()&&b==null){cost.error="Некорректное число";return@button};val kind=kinds[if(group.checkedRadioButtonId==100)0 else 1];val updated=item.copy(name=name.text.toString().trim(),list=kind,shares=n,cost=b,widget=show.isChecked,currency=currency.text.toString().trim().uppercase(java.util.Locale.ROOT));if(existing!=null&&existing.list!=kind)store.remove(existing);store.replace(updated);if(item.widget!=updated.widget||existing==null&&updated.widget||existing!=null&&existing.list!=kind){StockWidget.applySelection(this,updated.list);if(existing!=null&&existing.list!=kind)StockWidget.applySelection(this,existing.list)};StockWidget.updateAll(this);if(existing==null&&store.quotes().none{it.symbol==updated.symbol})Refresh.now(this);mode=kind;d.dismiss();render() }
        val close=button("Закрыть"){d.dismiss()};secondaryAction(close,R.drawable.lucide_close);sheetAction(actions,close)
        if(existing!=null){
            val remove=button("Удалить"){d.dismiss();val(confirm,box)=modal("Удалить ${item.symbol}?");wide(box,button("Удалить"){store.remove(item);StockWidget.updateAll(this);confirm.dismiss();render()});wide(box,button("Отмена"){confirm.dismiss()})}
            warningAction(remove,R.drawable.lucide_trash);sheetAction(actions,remove)
        }
        primaryAction(save);sheetAction(actions,save,1.22f)
        wide(c,actions,2)
    }
    private fun MaterialSwitch.buttonTint(){val states=arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf());thumbTintList=ColorStateList(states,intArrayOf(accent,muted));trackTintList=ColorStateList(states,intArrayOf(if(dark)0xFF315D53.toInt() else 0xFFB4DED3.toInt(),if(dark)0xFF384957.toInt() else 0xFFD6DFE4.toInt()))}
    private fun widgetSettings(){
        val(d,c)=modal("Виджеты")
        val ids=StockWidget.ids(this)
        val kinds=mapOf("portfolio" to "Портфель","watch" to "Наблюдение","all" to "Все акции","marked" to "Отмеченные акции","gainers" to "Рост","losers" to "Падение")
        if(ids.isEmpty())wide(c,label("Добавьте Quantix на главный экран.",14,muted))
        for((i,id) in ids.withIndex()){
            val row=horizontal();val kind=store.prefs.getString("mode_$id","portfolio")
            val selectedOnly=kind=="marked"||kind in setOf("portfolio","watch","all")&&!store.prefs.getBoolean("all_$id",true)
            val count=WidgetRows.read(store,id).size
            weight(row,label("${i+1}. ${kinds[kind]?: "Портфель"}"+(if(selectedOnly&&kind!="marked")" · отмеченные" else "")+" · $count",14,fg,true))
            addIcon(row,R.drawable.lucide_settings,"Настроить виджет ${i+1}"){d.dismiss();startActivity(Intent(this,WidgetConfigActivity::class.java).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,id))}
            wide(c,row,2)
        }
        val refresh=button("Обновить котировки"){requestRefresh();d.dismiss()};textIcon(refresh,R.drawable.lucide_refresh);wide(c,refresh,2)
    }
    private fun settings(){
        val(d,c)=modal("Настройки")
        fun toggle(t:String,key:String,default:Boolean)=MaterialSwitch(themed()).apply{text=t;textSize=14f;setTextColor(fg);isChecked=store.prefs.getBoolean(key,default);buttonTint();minHeight=dp(42);wide(c,this,1)}
        val auto=toggle("Автообновление","auto",true);val alerts=toggle("Уведомления о движении акций","alerts",false);val sources=listOf("portfolio","watch","all");val sourceNames=listOf("Портфель","Наблюдение","Оба списка")
        val sourcesRow=horizontal();weight(sourcesRow,label("Источник уведомлений",13,muted))
        var source=AlertPolicy.scope(store.prefs.getString("alert_scope","watch"))
        val sourceButton=button(sourceNames[sources.indexOf(source)]){}
        moveChevron(sourceButton,R.drawable.lucide_chevron,accent);sourcesRow.addView(sourceButton);wide(c,sourcesRow,4)
        sourceButton.setOnClickListener{val popup=PopupMenu(this,sourceButton);sourceNames.forEachIndexed{i,n->popup.menu.add(0,i,0,n)};popup.setOnMenuItemClickListener{source=sources[it.itemId];sourceButton.text=sourceNames[it.itemId];true};popup.show()}
        val threshold=field("Порог изменения, %",store.prefs.getInt("alert_threshold",10).toString(),true);wide(c,threshold);val economy=toggle("Экономия аккумулятора","economy",true);val market=toggle("Лидеры рынка","leaders",true);val theme=toggle("Тёмная тема","theme",false);val dense=toggle("Компактный список","compact",true)
        val intervals=listOf(15L,30L,60L,120L,360L);var minutes=store.prefs.getLong("interval",15).takeIf{it in intervals}?:15L
        val row=horizontal();weight(row,label("Интервал обновления",13,muted));val interval=button("$minutes мин"){}
        moveChevron(interval,R.drawable.lucide_chevron,accent);row.addView(interval);wide(c,row,4)
        interval.setOnClickListener{val popup=PopupMenu(ContextThemeWrapper(this,if(dark)android.R.style.Theme_Material else android.R.style.Theme_Material_Light),interval);intervals.forEachIndexed{i,v->popup.menu.add(0,i,0,"$v мин")};popup.setOnMenuItemClickListener{minutes=intervals[it.itemId];interval.text="$minutes мин";true};popup.show()}
        wide(c,label("Android может отложить фоновое обновление.",11,muted),6)
        if(mode in setOf("portfolio","watch")){
            val widgets=horizontal();weight(widgets,label("Акции текущего списка в виджете",12,muted,true))
            addIcon(widgets,R.drawable.lucide_plus,"Добавить весь список в виджет"){store.setWidgets(mode,true);StockWidget.updateAll(this);Toast.makeText(this,"Список добавлен",Toast.LENGTH_SHORT).show()}
            addIcon(widgets,R.drawable.lucide_minus,"Убрать весь список из виджета"){store.setWidgets(mode,false);StockWidget.updateAll(this);Toast.makeText(this,"Список убран",Toast.LENGTH_SHORT).show()}
            wide(c,widgets,6)
        }
        val footer=horizontal();weight(footer,button("Отмена"){d.dismiss()})
        val save=button("Сохранить"){val limit=threshold.text.toString().toIntOrNull()?.takeIf{it in 1..100}?:10;store.prefs.edit().putBoolean("alerts",alerts.isChecked).putString("alert_scope",source).putInt("alert_threshold",limit).putBoolean("economy",economy.isChecked).putBoolean("auto",auto.isChecked).putBoolean("leaders",market.isChecked).putBoolean("theme",theme.isChecked).putBoolean("compact",dense.isChecked).putLong("interval",minutes).apply();if(alerts.isChecked&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),301);Refresh.schedule(this,true);if(auto.isChecked)Refresh.now(this);d.dismiss();animatePage=true;render()};fillButton(save,accent);val saveTint=if(dark)bg else Color.WHITE;save.setTextColor(saveTint);textIcon(save,R.drawable.lucide_check,saveTint);weight(footer,save);wide(c,footer,0)
    }
    private fun importFile(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),101)}
    private fun exportFile(){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Quantix_${mode}.csv"),102)}
    @Deprecated("Activity result") override fun onActivityResult(req:Int,result:Int,data:Intent?){super.onActivityResult(req,result,data);if(result!=RESULT_OK)return;val uri=data?.data?:return;val kind=if(mode=="portfolio")"portfolio" else "watch"
        runCatching{if(req==101){val raw=contentResolver.openInputStream(uri)?.use{stream->val b=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);var total=0;while(true){val n=stream.read(buffer);if(n<0)break;total+=n;require(total<=2*1024*1024){"Файл больше 2 МБ"};b.write(buffer,0,n)};b.toString("UTF-8")}?:error("Файл не открыт");val items=store.parseImport(raw,kind);require(items.isNotEmpty()){ "Нет распознанных тикеров" };val count=store.importAssets(items);val goals=targetBook.importWindows(raw);StockWidget.updateAll(this);Refresh.now(this);val(d,c)=modal("Импорт завершён");wide(c,label("Распознано: ${items.size}\nНовых позиций: $count\nИмпортировано ценовых целей: $goals\nДубликаты объединены по списку и тикеру.",16,fg),14);wide(c,button("OK"){d.dismiss();render()},2)}else if(req==102){val items=store.assets().filter{mode=="all"||it.list==mode};contentResolver.openOutputStream(uri,"wt")?.use{it.write(Core.exportCsv(items).toByteArray(Charsets.UTF_8))}?:error("Файл недоступен");Toast.makeText(this,"Экспорт завершён",Toast.LENGTH_SHORT).show()}}.onFailure{val(d,c)=modal("Ошибка файла");c.addView(label(it.message?:"Не удалось обработать файл",14,red));wide(c,button("OK"){d.dismiss()})}}
    private class Spark(context:android.content.Context,private val points:List<Double>,private val lineColor:Int,private val selection:((Int,Double)->Unit)?=null):View(context){
        private val density=resources.displayMetrics.density
        private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=lineColor;strokeWidth=1.8f*density;style=Paint.Style.STROKE;strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
        private val areaPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.FILL}
        private val marker=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=lineColor;strokeWidth=density;style=Paint.Style.FILL}
        private val path=Path();private val area=Path();private var xs=FloatArray(0);private var ys=FloatArray(0);private var selected=-1
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            super.onSizeChanged(w,h,oldw,oldh);path.reset();area.reset()
            if(points.size<2||w<=0||h<=0)return
            val pad=6f*density;val lo=points.minOrNull()!!;val hi=points.maxOrNull()!!;val span=hi-lo
            val rangeW=(w-2*pad).coerceAtLeast(1f);val rangeH=(h-2*pad).coerceAtLeast(1f)
            xs=FloatArray(points.size);ys=FloatArray(points.size)
            points.forEachIndexed{i,p->val x=pad+rangeW*i/(points.size-1);val y=if(span==0.0)h/2f else h-pad-((p-lo)/span*rangeH).toFloat();xs[i]=x;ys[i]=y;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)}
            area.set(path);area.lineTo(xs.last(),h-pad);area.lineTo(xs.first(),h-pad);area.close()
            areaPaint.shader=LinearGradient(0f,0f,0f,h.toFloat(),Color.argb(55,Color.red(lineColor),Color.green(lineColor),Color.blue(lineColor)),Color.TRANSPARENT,Shader.TileMode.CLAMP)
        }
        override fun onDraw(canvas:Canvas){super.onDraw(canvas);if(xs.isEmpty())return;canvas.drawPath(area,areaPaint);canvas.drawPath(path,line);if(selected in xs.indices){canvas.drawLine(xs[selected],0f,xs[selected],height.toFloat(),marker);canvas.drawCircle(xs[selected],ys[selected],3.5f*density,marker)}}
        override fun onTouchEvent(event:android.view.MotionEvent):Boolean{
            if(selection==null||xs.isEmpty())return super.onTouchEvent(event)
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE->{parent.requestDisallowInterceptTouchEvent(true);val i=((event.x-xs.first())/(xs.last()-xs.first())*(xs.size-1)).roundToInt().coerceIn(0,xs.lastIndex);if(i!=selected){selected=i;selection.invoke(i,points[i]);invalidate()};return true}
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{parent.requestDisallowInterceptTouchEvent(false);if(event.actionMasked==MotionEvent.ACTION_UP)performClick();return true}
            };return false
        }
        override fun performClick():Boolean{super.performClick();return true}
    }
}
