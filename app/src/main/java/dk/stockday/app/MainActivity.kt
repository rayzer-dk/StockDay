package dk.stockday.app

import android.app.Activity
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

class MainActivity:Activity(){
    private lateinit var store:Store
    private lateinit var root:LinearLayout
    private var currentScroll:ScrollView?=null
    private var renderedMode:String?=null
    private var mode="portfolio";private var dark=false;private var selected:String?=null
    private var bg=0;private var card=0;private var fg=0;private var muted=0;private var accent=0;private var green=0;private var red=0
    private val ui=Handler(Looper.getMainLooper());private val net=Executors.newFixedThreadPool(2)
    private var dialog:Dialog?=null
    private val rerender=Runnable{if(!isFinishing&&!isDestroyed)render()}
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,k->if(k in setOf("quotes","gainers","losers","updated","status","assets")){ui.removeCallbacks(rerender);ui.postDelayed(rerender,250)}}
    override fun onCreate(b:Bundle?){super.onCreate(b);store=Store(this);mode=b?.getString("mode")?:"portfolio";readIntent(intent);store.prefs.registerOnSharedPreferenceChangeListener(listener);Refresh.schedule(this);render();if(store.prefs.getLong("updated",0L)==0L)Refresh.now(this)}
    override fun onNewIntent(i:Intent){super.onNewIntent(i);setIntent(i);readIntent(i);render()}
    private fun readIntent(i:Intent){mode=i.getStringExtra("mode")?.takeIf{it in listOf("portfolio","watch","all","gainers","losers")}?:mode;selected=i.getStringExtra("symbol")}
    override fun onSaveInstanceState(b:Bundle){b.putString("mode",mode);super.onSaveInstanceState(b)}
    override fun onDestroy(){store.prefs.unregisterOnSharedPreferenceChangeListener(listener);ui.removeCallbacksAndMessages(null);net.shutdownNow();super.onDestroy()}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun color(s:String)=Color.parseColor(s)
    private fun palette(){dark=store.prefs.getBoolean("theme",false);bg=color(if(dark)"#0D1824" else "#F1F5F7");card=color(if(dark)"#192A39" else "#FFFFFF");fg=color(if(dark)"#EDF5F9" else "#142B3A");muted=color(if(dark)"#A7BBCB" else "#506677");accent=color(if(dark)"#59D6AE" else "#087F69");green=color(if(dark)"#64D9A5" else "#087950");red=color(if(dark)"#FF8991" else "#B7253A")}
    private fun shape(c:Int,r:Int=16)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    private fun vertical()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun horizontal()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun label(s:String,size:Int=14,c:Int=fg,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(c);if(bold)setTypeface(null,Typeface.BOLD);gravity=Gravity.CENTER_VERTICAL}
    private fun button(s:String,on:()->Unit)=TextView(this).apply{text=s;setTextColor(accent);textSize=14f;gravity=Gravity.CENTER;setTypeface(null,Typeface.BOLD);minHeight=dp(44);setPadding(dp(10),dp(6),dp(10),dp(6));background=shape(card,12);isClickable=true;isFocusable=true;setOnClickListener{on()}}
    private fun wide(parent:LinearLayout,v:View,margin:Int=6){parent.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(margin)})}
    private fun block(parent:LinearLayout):LinearLayout=vertical().apply{background=shape(card);setPadding(dp(14),dp(12),dp(14),dp(12));wide(parent,this,8)}
    private fun weight(parent:LinearLayout,v:View,w:Float=1f){parent.addView(v,LinearLayout.LayoutParams(0,-2,w))}
    private fun changeColor(n:Double?)=when{n==null->muted;n>0->green;n<0->red;else->muted}
    private fun render(){
        val previousY=if(renderedMode==mode)currentScroll?.scrollY?:0 else 0;renderedMode=mode;palette();val scroll=ScrollView(this).apply{isFillViewport=true;setBackgroundColor(bg)};root=vertical().apply{setPadding(dp(14),dp(12),dp(14),dp(16));setBackgroundColor(bg)};scroll.addView(root);setContentView(scroll);currentScroll=scroll;scroll.post{scroll.scrollTo(0,previousY)}
        scroll.setOnApplyWindowInsetsListener{v,i->if(android.os.Build.VERSION.SDK_INT>=30){val a=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());v.setPadding(a.left,a.top,a.right,a.bottom)}else{v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)};i};scroll.requestApplyInsets();if(android.os.Build.VERSION.SDK_INT>=30)window.insetsController?.setSystemBarsAppearance(if(dark)0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        val header=horizontal();val brand=vertical();brand.addView(label("StockDay",28,fg,true));brand.addView(label("РЫНОК  /  МОИ АКЦИИ",10,muted,true));weight(header,brand);header.addView(button("↻"){Refresh.now(this);Toast.makeText(this,"Запрос обновления отправлен",Toast.LENGTH_SHORT).show()});header.addView(button("Настройки"){settings()});wide(root,header,12)
        val tabs=horizontal();for((key,name) in listOf("portfolio" to "Портфель","watch" to "Наблюдение","gainers" to "Рынок")){val active=key==mode||(key=="gainers"&&mode=="losers")||(key=="portfolio"&&mode=="all");val v=button(name){mode=key;selected=null;render()};if(active){v.background=shape(accent,12);v.setTextColor(if(dark)bg else Color.WHITE)};weight(tabs,v)};wide(root,tabs,10)
        val status=store.prefs.getString("status","Нет котировок").orEmpty();wide(root,label("Последняя загрузка: ${Format.date(store.prefs.getLong("updated",0))}  ·  $status",12,muted),10)
        val assets=store.assets();val quotes=store.quotes().associateBy{it.symbol}
        if(mode in setOf("gainers","losers")){
            val row=horizontal();weight(row,button(if(mode=="gainers")"✓ Рост" else "Рост"){mode="gainers";render()});weight(row,button(if(mode=="losers")"✓ Падение" else "Падение"){mode="losers";render()});wide(root,row)
            wide(root,label("Топ-10 · выборка рынка США",17,fg,true));wide(root,label("Данные Yahoo Finance; не весь мировой рынок.",12,muted));val q=store.quotes(mode)
            if(q.isEmpty())wide(block(root),label("Нет данных. Обновите котировки.",15,muted))
            q.forEach{item->quoteCard(null,item,item.symbol,item.name){editAsset(Asset(item.symbol,item.name,"watch"))}}
        }else{
            val list=assets.filter{mode=="all"||it.list==mode};val display=if(mode=="all")list.distinctBy{it.symbol} else list
            if(mode=="portfolio"){
                val summary=block(root);summary.addView(label("Стоимость портфеля",13,muted,true))
                val holdings=list.mapNotNull{a->val q=quotes[a.symbol]?:return@mapNotNull null;val n=a.shares?:return@mapNotNull null;if(q.currency.isBlank())return@mapNotNull null;Triple(a,q,n)}
                if(holdings.isEmpty())summary.addView(label("—",30,fg,true)) else holdings.groupBy{it.second.currency}.forEach{(cur,items)->summary.addView(label("${Format.money(items.sumOf{it.second.price*it.third})} $cur",26,fg,true));val known=items.mapNotNull{Core.pnl(it.first,it.second)};val pnl=if(known.isEmpty())null else known.sum();summary.addView(label("P/L ${Format.money(pnl)} $cur · ${known.size}/${items.size} поз.",14,changeColor(pnl),true))}
                summary.addView(label("${list.size} позиций · оценено ${holdings.size}. Валюты не суммируются.",12,muted))
            }
            val actions=horizontal();weight(actions,button("+ Добавить"){search()});weight(actions,button("Импорт"){importFile()});weight(actions,button("Экспорт"){exportFile()});wide(root,actions,10)
            if(display.isEmpty()){val empty=block(root);empty.addView(label("Список пока пуст",19,fg,true));empty.addView(label("Найдите компанию по названию или тикеру либо импортируйте файл.",14,muted));wide(empty,button("Найти акцию"){search()})}
            display.sortedWith(compareBy<Asset>{if(it.symbol==selected)0 else 1}.thenBy{it.symbol}).forEach{a->quoteCard(a,quotes[a.symbol],a.symbol,a.name){editAsset(a)}}
        }
        wide(root,label("Источник: Yahoo Finance · котировки могут быть задержаны. StockDay 0.1.2",11,muted),0)
    }
    private fun quoteCard(a:Asset?,q:Quote?,symbol:String,name:String,click:()->Unit){val v=block(root);val r=horizontal();val left=vertical();left.addView(label(symbol,19,fg,true));left.addView(label(name.ifBlank{q?.name.orEmpty()}.ifBlank{symbol},13,muted).apply{maxLines=2});weight(r,left);val right=vertical().apply{gravity=Gravity.END};right.addView(label("${Format.money(q?.price)} ${q?.currency.orEmpty()}",18,fg,true));right.addView(label(Format.change(q?.percent),14,changeColor(q?.percent),true));r.addView(right);v.addView(r)
        if(q!=null&&q.history.size>1)v.addView(Spark(this,q.history,changeColor(q.percent)),LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(5)})
        if(a?.list=="portfolio"){val pnl=q?.let{Core.pnl(a,it)};v.addView(label("Кол-во: ${a.shares?:"—"}   P/L: ${Format.money(pnl)} ${q?.currency.orEmpty()}",12,changeColor(pnl)))}
        val row=horizontal();weight(row,label(if(q==null)"Нет котировки" else "Рынок: ${Format.date(q.time)} · загрузка: ${Format.date(q.fetched)}"+if(Core.stale(q.fetched,System.currentTimeMillis(),store.prefs.getLong("interval",15)))" · устарели" else "",11,muted));row.addView(button(if(a==null)"+" else if(a.widget)"В виджете" else "Настроить",click));v.addView(row);v.setOnClickListener{click()}
    }
    private fun modal(title:String):Pair<Dialog,LinearLayout>{dialog?.dismiss();val d=Dialog(this);dialog=d;val scroll=ScrollView(this);val content=vertical().apply{background=shape(card,22);setPadding(dp(20),dp(20),dp(20),dp(16))};scroll.addView(content);content.addView(label(title,22,fg,true));d.setContentView(scroll);d.window?.setBackgroundDrawableResource(android.R.color.transparent);d.show();d.window?.setLayout((resources.displayMetrics.widthPixels-dp(32)).coerceAtMost(dp(520)), -2);d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);return d to content}
    private fun field(hint:String,value:String="",numeric:Boolean=false)=EditText(this).apply{this.hint=hint;setText(value);setTextColor(fg);setHintTextColor(muted);textSize=16f;setSingleLine(true);if(numeric)inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; backgroundTintList=ColorStateList.valueOf(accent)}
    private fun search(){val(d,c)=modal("Найти акцию");val input=field("Название или тикер");wide(c,input);val results=vertical();wide(c,results);val h=Handler(Looper.getMainLooper());var generation=0;var pending:Runnable?=null
        fun manual(){val sym=Core.symbol(input.text.toString());if(sym==null){input.error="Введите корректный тикер";return};d.dismiss();editAsset(Asset(sym,list=if(mode=="portfolio")"portfolio" else "watch"))}
        wide(c,button("Добавить тикер вручную"){manual()});wide(c,button("Закрыть"){d.dismiss()});input.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){val q=s.toString().trim();val token=++generation;pending?.let{h.removeCallbacks(it)};results.removeAllViews();if(q.length<2)return;results.addView(label("Поиск…",13,muted));val job=Runnable{net.submit{val res=runCatching{Market.search(q)};h.post{if(token!=generation||!d.isShowing)return@post;results.removeAllViews();res.onSuccess{hits->if(hits.isEmpty())results.addView(label("Ничего не найдено",13,muted));hits.forEach{hit->wide(results,button("${hit.symbol}  ·  ${hit.name}\n${hit.exchange}"){d.dismiss();editAsset(Asset(hit.symbol,hit.name,if(mode=="portfolio")"portfolio" else "watch"))})}}.onFailure{results.addView(label("Поиск недоступен. Можно ввести тикер вручную.",13,red))}}}};pending=job;h.postDelayed(job,450)};override fun afterTextChanged(e:Editable?){} });d.setOnDismissListener{generation++;pending?.let{h.removeCallbacks(it)}}
    }
    private fun editAsset(a:Asset){val existing=store.assets().firstOrNull{it.symbol==a.symbol&&it.list==a.list};val item=existing?:a;val(d,c)=modal(item.symbol);c.addView(label(item.name,14,muted));val name=field("Название",item.name);wide(c,name);val kinds=listOf("portfolio","watch");val group=RadioGroup(this).apply{orientation=RadioGroup.HORIZONTAL};for((i,t) in listOf("Портфель","Наблюдение").withIndex())group.addView(RadioButton(this).apply{id=100+i;text=t;setTextColor(fg);buttonTintList=ColorStateList.valueOf(accent)});group.check(100+kinds.indexOf(item.list).coerceAtLeast(0));wide(c,group);val shares=field("Количество акций",item.shares?.toString().orEmpty(),true);val cost=field("Цена покупки за акцию",item.cost?.toString().orEmpty(),true);wide(c,shares);wide(c,cost);c.addView(label("Цена покупки в валюте котировки.",12,muted));val show=Switch(this).apply{text="Показывать в виджете";setTextColor(fg);isChecked=item.widget;buttonTint()};wide(c,show)
        wide(c,button("Сохранить"){val n=Core.number(shares.text.toString());val b=Core.number(cost.text.toString());if(shares.text.isNotBlank()&&n==null){shares.error="Некорректное число";return@button};if(cost.text.isNotBlank()&&b==null){cost.error="Некорректное число";return@button};val kind=kinds[if(group.checkedRadioButtonId==100)0 else 1];val updated=item.copy(name=name.text.toString().trim(),list=kind,shares=n,cost=b,widget=show.isChecked);if(existing!=null&&existing.list!=kind)store.remove(existing);store.replace(updated);StockWidget.updateAll(this);Refresh.now(this);mode=kind;d.dismiss();render()});if(existing!=null)wide(c,button("Удалить из списка"){d.dismiss();val(confirm,box)=modal("Удалить ${item.symbol}?");wide(box,button("Удалить"){store.remove(item);StockWidget.updateAll(this);confirm.dismiss();render()});wide(box,button("Отмена"){confirm.dismiss()})});wide(c,button("Закрыть"){d.dismiss()})
    }
    private fun Switch.buttonTint(){thumbTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(accent,muted))}
    private fun settings(){val(d,c)=modal("Настройки");fun toggle(t:String,key:String,default:Boolean)=Switch(this).apply{text=t;setTextColor(fg);isChecked=store.prefs.getBoolean(key,default);buttonTint();wide(c,this)}
        val auto=toggle("Автообновление", "auto",true);val market=toggle("Обновлять лидеров рынка","leaders",true);val theme=toggle("Тёмная тема","theme",false);wide(c,label("Интервал (минуты)",14,muted));val intervals=listOf(15L,30L,60L,120L,360L);val spinner=Spinner(this);spinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,intervals.map{"$it мин"});spinner.setSelection(intervals.indexOf(store.prefs.getLong("interval",15)).coerceAtLeast(0));wide(c,spinner);wide(c,label("Android может отложить фоновое обновление. Настройки отдельных виджетов доступны на самом виджете.",13,muted));wide(c,button("Сохранить"){store.prefs.edit().putBoolean("auto",auto.isChecked).putBoolean("leaders",market.isChecked).putBoolean("theme",theme.isChecked).putLong("interval",intervals[spinner.selectedItemPosition]).apply();Refresh.schedule(this);if(auto.isChecked)Refresh.now(this);d.dismiss();render()});wide(c,button("Закрыть"){d.dismiss()})}
    private fun importFile(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),101)}
    private fun exportFile(){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"StockDay_${mode}.csv"),102)}
    @Deprecated("Activity result") override fun onActivityResult(req:Int,result:Int,data:Intent?){super.onActivityResult(req,result,data);if(result!=RESULT_OK)return;val uri=data?.data?:return;val kind=if(mode=="portfolio")"portfolio" else "watch"
        runCatching{if(req==101){val raw=contentResolver.openInputStream(uri)?.use{stream->val b=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);var total=0;while(true){val n=stream.read(buffer);if(n<0)break;total+=n;require(total<=2*1024*1024){"Файл больше 2 МБ"};b.write(buffer,0,n)};b.toString("UTF-8")}?:error("Файл не открыт");val items=store.parseImport(raw,kind);require(items.isNotEmpty()){ "Нет распознанных тикеров" };val count=store.importAssets(items);StockWidget.updateAll(this);Refresh.now(this);val(d,c)=modal("Импорт завершён");c.addView(label("Распознано: ${items.size}\nНовых позиций: $count\nДубликаты объединены по списку и тикеру.",16,fg));wide(c,button("OK"){d.dismiss();render()})}else if(req==102){val items=store.assets().filter{mode=="all"||it.list==mode};contentResolver.openOutputStream(uri,"wt")?.use{it.write(Core.exportCsv(items).toByteArray(Charsets.UTF_8))}?:error("Файл недоступен");Toast.makeText(this,"Экспорт завершён",Toast.LENGTH_SHORT).show()}}.onFailure{val(d,c)=modal("Ошибка файла");c.addView(label(it.message?:"Не удалось обработать файл",14,red));wide(c,button("OK"){d.dismiss()})}}
    private class Spark(context:android.content.Context,val points:List<Double>,val color:Int):View(context){override fun onDraw(canvas:Canvas){super.onDraw(canvas);if(points.size<2)return;val lo=points.minOrNull()!!;val hi=points.maxOrNull()!!;val range=(hi-lo).takeIf{it>0}?:1.0;val path=Path();val pad=5f;points.forEachIndexed{i,p->val x=pad+(width-2*pad)*i/(points.size-1);val y=height-pad-((p-lo)/range*(height-2*pad)).toFloat();if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};canvas.drawPath(path,Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=this@Spark.color;strokeWidth=2.5f;style=Paint.Style.STROKE;strokeJoin=Paint.Join.ROUND})}}
}
