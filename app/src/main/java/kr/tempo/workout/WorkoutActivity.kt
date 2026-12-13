package kr.tempo.workout

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.util.TypedValue
import android.view.*
import android.widget.*
import android.animation.ObjectAnimator
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

private const val BG="#141418"
private const val WHITE="#F5F3F8"
private const val MUTED="#AAA7B4"
private const val LILAC="#D0BFFF"
private const val DEEP="#231D34"
private const val SURFACE="#242429"
private fun color(s:String)=Color.parseColor(s)
private fun rounded(c:String,r:Float)=GradientDrawable().apply {setColor(color(c));cornerRadius=r}
private val dateFmt=DateTimeFormatter.ofPattern("M월 d일 EEEE",Locale.KOREAN)

private class Dial(context:Context):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.BUTT}
    var fraction=0f
        set(value){field=value;invalidate()}
    override fun onDraw(canvas:Canvas) {
        val scale=min(width/250f,height/250f)
        canvas.save();canvas.translate(width/2f,height/2f);canvas.scale(scale,scale)
        paint.strokeWidth=3f
        for(i in 0 until 90){
            paint.color=color(if(i<90*fraction) "#312641" else "#AC99CC")
            canvas.drawLine(0f,if(i%5==0) -105f else -111f,0f,-121f,paint)
            canvas.rotate(4f)
        }
        canvas.restore()
    }
}

class WorkoutActivity:Activity() {
    private lateinit var state:Session
    private lateinit var outer:FrameLayout
    private lateinit var page:FrameLayout
    private var calendar=false
    private var selected=LocalDate.now()
    private var month=YearMonth.from(selected)
    private var overlay:FrameLayout?=null
    private var total:TextView?=null
    private var rest:TextView?=null
    private var skipButton: TextView? = null
    private var dial:Dial?=null
    private var lastSecond=-1L
    private var lastSize=0L
    private val sx get()=page.width/390f
    private val sy get()=page.height/750f
    private val handler=Handler(Looper.getMainLooper())
    private val tick=object:Runnable {
        override fun run(){refresh();handler.postDelayed(this,100)}
    }
    override fun onCreate(saved:Bundle?) {
        super.onCreate(saved);state=Session(this)
        calendar=saved?.getBoolean("calendar")?:false
        selected=LocalDate.parse(saved?.getString("date")?:LocalDate.now().toString())
        month=YearMonth.from(selected)
        outer=FrameLayout(this);outer.setBackgroundColor(color(BG))
        page=FrameLayout(this); outer.addView(page)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        outer.setOnApplyWindowInsetsListener { v,insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        page.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
            val size=page.width.toLong()*100000+page.height
            if(page.width>0 && page.height>0 && size!=lastSize){lastSize=size;page.post{render()}}
        }
        setContentView(outer)
        if(Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if(overlay!=null) closeOverlay() else if(calendar){calendar=false;render()} else finish()
            }
        }
        if(state.active) startForegroundService(Intent(this,WorkoutService::class.java))
    }
    override fun onSaveInstanceState(b:Bundle){super.onSaveInstanceState(b);b.putBoolean("calendar",calendar);b.putString("date",selected.toString())}
    override fun onResume(){super.onResume();handler.post(tick)}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    override fun onBackPressed(){if(overlay!=null) closeOverlay() else if(calendar){calendar=false;render()}else super.onBackPressed()}
    private fun put(v:View,x:Int,y:Int,w:Int,h:Int,parent:FrameLayout=page) {
        parent.addView(v,FrameLayout.LayoutParams((w*sx).roundToInt(),(h*sy).roundToInt()).apply {
            leftMargin=(x*sx).roundToInt();topMargin=((y-35)*sy).roundToInt()
        })
    }
    private fun box(x:Int,y:Int,w:Int,h:Int,c:String,r:Int=0,parent:FrameLayout=page):View {
        val v=View(this);v.background=rounded(c,r*sx);put(v,x,y,w,h,parent);return v
    }
    private fun label(s:String,x:Int,y:Int,w:Int,h:Int,size:Int,c:String=WHITE,
                      align:Int=Gravity.START,bold:Boolean=false,parent:FrameLayout=page,action:(()->Unit)?=null):TextView {
        val v=TextView(this);v.text=s;v.setTextColor(color(c));v.includeFontPadding=false
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX,size*min(sx,sy*1.12f))
        v.typeface=Typeface.create("sans-serif",if(bold) Typeface.BOLD else Typeface.NORMAL)
        v.gravity=align or Gravity.CENTER_VERTICAL;v.isSingleLine=true
        if(action!=null)v.setOnClickListener {action()}
        put(v,x,y,w,h,parent);return v
    }
    private fun button(s:String,x:Int,y:Int,w:Int,h:Int,bg:String,fg:String,parent:FrameLayout=page,action:()->Unit){
        label(s,x,y,w,h,18,fg,Gravity.CENTER,true,parent,action).apply {background=rounded(bg,16*sx)}
    }
    private fun render() {
        if(page.width<=0)return
        page.removeAllViews();overlay=null;dial=null;total=null;rest=null;lastSecond=-1
        val logo = ImageView(this).apply { setImageResource(R.drawable.orbit) }
        put(logo,21,55,23,23)
        label("Tempo",50,46,110,44,27,bold=true)
        label(LocalDate.now().format(dateFmt),180,53,187,32,14,MUTED,Gravity.END)
        if(calendar) drawCalendar() else workout()
        box(0,729,390,1,"#323237")
        listOf("운동","달력").forEachIndexed { i,t->
            val x=58+162*i;val on=calendar==(i==1)
            if(on)box(x,741,111,39,SURFACE,20)
            label(t,x-8,733,127,51,16,if(on)LILAC else MUTED,Gravity.CENTER,true){if(!on){calendar=i==1;render()}}
        }
    }
    private fun workout(){
        box(20,122,350,302,LILAC,26)
        dial=Dial(this).also {put(it,70,148,250,250)}
        label("남은 휴식",91,226,208,26,15,DEEP,Gravity.CENTER,true)
        rest=label("00:00",65,251,260,66,54,DEEP,Gravity.CENTER)
        skipButton = label("휴식 건너뛰기",135,320,120,36,14,"#352847",Gravity.CENTER,true) {
            startService(WorkoutService.skipIntent(this, state.deadline))
        }.apply { background = rounded("#BDABE9", 18*sx) }
        label("전체 운동 시간",24,449,182,35,17,MUTED)
        total=label("00:00",193,443,173,46,26,WHITE,Gravity.END,true)
        box(24,503,342,1,"#343439")
        label("세트 사이 휴식",24,511,165,48,17,MUTED){settings()}
        label("${state.setting/60}분 ${state.setting%60}초   ›",186,511,180,48,19,LILAC,Gravity.END){settings()}
        if(state.active)button("운동 종료",20,649,350,56,SURFACE,WHITE){confirmEnd()}
        else button("운동 시작",20,649,350,56,WHITE,BG){requestStart()}
        refresh()
    }
    private fun refresh(){
        if(rest==null)return
        val now=SystemClock.elapsedRealtime();val left=state.remaining(now)
        val elapsed=clockText(state.elapsed(now)/1000)
        if(total?.text?.toString()!=elapsed)total?.text=elapsed
        if(lastSecond!=left){
            skipButton?.visibility = if (left > 0) View.VISIBLE else View.GONE
            rest?.text=clockText(left);val target=left.toFloat()/state.restLength
            dial?.let { if(lastSecond>=0 && lastSecond!=left)ObjectAnimator.ofFloat(it,"fraction",it.fraction,target).apply{duration=180;start()} else it.fraction=target }
            lastSecond=left
        }
    }
    private fun requestStart(){
        if (!android.provider.Settings.canDrawOverlays(this)) {
            val settings = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName"))
            if (settings.resolveActivity(packageManager) != null) {
                startActivityForResult(settings, 42)
                return
            }
        }
        requestNotificationAndStart()
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==42 && !state.active) requestNotificationAndStart()
    }
    private fun requestNotificationAndStart(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),41)
        else begin()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results);if(code==41 && results.isNotEmpty())begin()
    }
    private fun begin(){state.begin();startForegroundService(Intent(this,WorkoutService::class.java));render()}
    private fun modal():FrameLayout {
        closeOverlay();val layer=FrameLayout(this);layer.setBackgroundColor(color("#BF08070B"));layer.setOnClickListener {closeOverlay()}
        for(i in 0 until page.childCount)page.getChildAt(i).importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        page.addView(layer,FrameLayout.LayoutParams(-1,-1));overlay=layer
        layer.alpha=0f;layer.animate().alpha(1f).setDuration(160).start();return layer
    }
    private fun closeOverlay(){overlay?.let(page::removeView);overlay=null;for(i in 0 until page.childCount)page.getChildAt(i).importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_AUTO}
    private fun confirmEnd(){
        val layer=modal()
        box(24,305,342,176,"#EFEBF6",24,layer).isClickable=true
        label("운동을 종료할까요?",42,330,306,43,23,"#241F2D",Gravity.CENTER,true,layer)
        button("계속 운동",42,400,145,52,"#58407D","#FFFFFF",layer){closeOverlay()}
        button("운동 종료",199,400,149,52,"#DFD8E8","#342D3E",layer){
            state.finish();stopService(Intent(this,WorkoutService::class.java));selected=LocalDate.now();month=YearMonth.from(selected);render()
        }
    }
    private fun settings(){
        val layer=modal()
        box(0,396,390,430,"#29282E",24,layer).isClickable=true
        box(173,409,44,4,"#66636C",2,layer)
        label("세트 사이 휴식",25,438,340,44,27,WHITE,Gravity.START,true,layer)
        fun picker(x:Int,value:Int,unit:String):NumberPicker {
            box(x,516,166,130,"#302E36",18,layer);box(x+7,558,152,46,"#45404F",11,layer)
            val v=NumberPicker(this);v.minValue=0;v.maxValue=59;v.wrapSelectorWheel=true
            v.descendantFocusability=NumberPicker.FOCUS_BLOCK_DESCENDANTS
            v.displayedValues=Array(60) { "$it $unit" };v.value=value;v.contentDescription="$unit 선택"
            if(Build.VERSION.SDK_INT>=29){v.textColor=color("#E4D8FF");v.textSize=23*sx;v.selectionDividerHeight=0}
            put(v,x,513,166,136,layer);return v
        }
        val m=picker(24,state.setting/60,"분");val s=picker(200,state.setting%60,"초")
        button("저장",24,681,342,58,LILAC,DEEP,layer){
            val seconds=m.value*60+s.value
            if(seconds==0)Toast.makeText(this,"1초 이상 선택해 주세요",Toast.LENGTH_SHORT).show()
            else {state.setting=seconds;render()}
        }
    }
    private fun drawCalendar(){
        val entries=state.history();val zone=ZoneId.systemDefault()
        fun date(e:Entry)=Instant.ofEpochMilli(e.end).atZone(zone).toLocalDate()
        val dates=entries.map(::date).toSet()
        label("운동 기록",22,112,348,56,36,bold=true);box(20,192,350,333,SURFACE,26)
        label("${month.year}년 ${month.monthValue}월",41,207,215,42,23,bold=true)
        fun shift(n:Long){month=month.plusMonths(n);selected=month.atDay(1);render()}
        label("‹",257,202,45,50,28,MUTED,Gravity.CENTER){shift(-1)}.contentDescription="이전 달"
        label("›",307,202,45,50,28,MUTED,Gravity.CENTER){shift(1)}.contentDescription="다음 달"
        "일월화수목금토".forEachIndexed { i,c->label(c.toString(),34+i*46,258,46,30,13,MUTED,Gravity.CENTER) }
        val offset=month.atDay(1).dayOfWeek.value%7
        val gap=if(offset+month.lengthOfMonth()>35) 37 else 43
        for(day in 1..month.lengthOfMonth()){
            val d=month.atDay(day);val slot=offset+day-1;val x=34+slot%7*46;val y=296+slot/7*gap
            if(d==selected)box(x+5,y-2,36,36,LILAC,18)
            label(day.toString(),x,y-3,46,38,17,if(d==selected)DEEP else WHITE,Gravity.CENTER){selected=d;render()}
            if(d in dates)box(x+21,y+27,4,4,if(d==selected)DEEP else LILAC,2)
        }
        label(selected.format(dateFmt),24,548,310,32,18,bold=true)
        val list=entries.filter{date(it)==selected}
        if(list.isEmpty()){label("운동 기록 없음",24,607,342,66,16,MUTED,Gravity.CENTER);return}
        val scroll=ScrollView(this);val rows=LinearLayout(this);rows.orientation=LinearLayout.VERTICAL;scroll.addView(rows);put(scroll,20,602,350,116)
        val fmt=DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        for(e in list){
            val row=LinearLayout(this);row.gravity=Gravity.CENTER_VERTICAL;row.setPadding((18*sx).toInt(),0,(18*sx).toInt(),0)
            row.background=rounded(SURFACE,20*sx)
            rows.addView(row,LinearLayout.LayoutParams(-1,(93*sy).toInt()).apply{bottomMargin=(7*sy).toInt()})
            val bar=View(this);bar.background=rounded(LILAC,2*sx);row.addView(bar,(4*sx).toInt(),(40*sy).toInt())
            val range=TextView(this);range.setPadding((12*sx).toInt(),0,0,0);range.text="운동 시간\n"+fmt.format(Instant.ofEpochMilli(e.start))+" – "+fmt.format(Instant.ofEpochMilli(e.end))
            range.setTextColor(color(WHITE));range.setTextSize(TypedValue.COMPLEX_UNIT_PX,16*sx);row.addView(range,LinearLayout.LayoutParams(0,-2,1f))
            val length=TextView(this);val sec=e.duration/1000;length.text="${sec/60}분 ${sec%60}초";length.setTextColor(color(WHITE));length.setTypeface(null,Typeface.BOLD);length.setTextSize(TypedValue.COMPLEX_UNIT_PX,26*sx);row.addView(length)
        }
    }
}
