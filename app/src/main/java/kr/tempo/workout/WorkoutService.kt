package kr.tempo.workout

import android.app.*
import android.content.*
import android.graphics.*
import android.media.AudioAttributes
import android.os.*
import android.view.View
import android.widget.RemoteViews

class WorkoutService : Service() {
    companion object {
        private const val SKIP_REST = "kr.tempo.workout.SKIP_REST"
        fun skipIntent(context: Context, deadline: Long) =
            Intent(context, WorkoutService::class.java).setAction(SKIP_REST)
                .setData(android.net.Uri.parse("tempo://rest/$deadline"))
    }

    private lateinit var state: Session
    private val handler = Handler(Looper.getMainLooper())
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val restOverlay by lazy { RestOverlay(this) }
    private var registered = false
    private var lastKey = ""
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val restWakeLock by lazy {
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Tempo:rest").apply { setReferenceCounted(false) }
    }

    private fun signalRestEnd() {
        @Suppress("DEPRECATION")
        val vibrator = getSystemService(Vibrator::class.java)
        val pulse = VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(pulse, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pulse, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.elapsedRealtime()
            when(intent.action) {
                Intent.ACTION_SCREEN_OFF -> { restOverlay.dismiss(); state.lock(now) }
                Intent.ACTION_USER_PRESENT -> state.unlock(now)
                Intent.ACTION_SCREEN_ON -> if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) state.unlock(now)
            }
            refresh()
        }
    }
    private fun refresh() {
        handler.removeCallbacks(tick)
        if (!state.active) { stopSelf(); return }
        val now = SystemClock.elapsedRealtime()
        val remainingMs = state.deadline - now
        if (remainingMs > 0 && !restWakeLock.isHeld) restWakeLock.acquire(remainingMs + 2000)
        state.tick(now)
        if (remainingMs <= 0 && restWakeLock.isHeld) restWakeLock.release()
        if (state.popupPending && power.isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            restOverlay.show(
                clockText(state.elapsed(now) / 1000),
                onPresented = { if (state.takeRestVibration()) signalRestEnd() },
                onFinished = state::popupShown
            )
        }
        val key = "${state.remaining(now)}:${state.deadline}:${state.locked>=0 && now-state.locked>=10000}"
        if (key!=lastKey) { notifications.notify(1,notification(now)); lastKey=key }
        // The system chronometer advances independently. Wake only for the
        // next visible change, set qualification, or session checkpoint.
        var delay = 30_000L
        if (state.deadline > now) delay = (state.deadline - now - 1) % 1000 + 1
        if (state.locked >= 0 && now < state.locked + 10_000) {
            delay = minOf(delay, state.locked + 10_000 - now)
        }
        if (state.popupPending && power.isInteractive) delay = minOf(delay, 1000L)
        handler.postDelayed(tick, delay)
    }
    private val tick = Runnable { refresh() }
    private fun open() = PendingIntent.getActivity(this,0,Intent(this,WorkoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
    private fun notification(now: Long): Notification {
        val left=state.remaining(now)
        val skip = if (left > 0) PendingIntent.getService(
            this, 0, skipIntent(this, state.deadline), PendingIntent.FLAG_IMMUTABLE
        ) else null
        val content=RemoteViews(packageName,R.layout.notification)
        val expanded=RemoteViews(packageName,R.layout.notification_expanded)
        for (view in listOf(content, expanded)) {
        view.setViewVisibility(R.id.skip, if (skip == null) View.GONE else View.VISIBLE)
        view.setOnClickPendingIntent(R.id.skip, skip)
        val showRing=state.deadline>0
        view.setViewVisibility(R.id.ring,if(showRing) View.VISIBLE else View.GONE)
        if(showRing) {
            val bitmap=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color=Color.rgb(48,46,54);canvas.drawCircle(80f,80f,78f,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=8f;paint.color=Color.rgb(85,78,96)
            canvas.drawCircle(80f,80f,72f,paint);paint.color=Color.rgb(208,191,255)
            canvas.drawArc(8f,8f,152f,152f,-90f,360f*left/state.restLength,false,paint)
            paint.style=Paint.Style.FILL;paint.color=Color.WHITE;paint.textAlign=Paint.Align.CENTER;paint.textSize=43f
            canvas.drawText(clockText(left),80f,if(view===expanded) 84f else 95f,paint)
            if(view===expanded) {paint.textSize=17f;canvas.drawText("남은 휴식",80f,109f,paint)}
            view.setImageViewBitmap(R.id.ring,bitmap)
            view.setContentDescription(R.id.ring,"남은 휴식 "+clockText(left))
        }
        view.setTextViewText(R.id.phase,if(showRing) "전체 운동 시간" else if(state.locked>=0 && now-state.locked>=10000) "세트 중" else "운동 중")
        view.setChronometer(R.id.total,state.start,if(showRing) "%s" else "전체 운동 시간  %s",true)
        }
        return Notification.Builder(this,"workout").setSmallIcon(R.drawable.notification_timer).setContentTitle("Tempo")
            .setContentText("남은 휴식 "+clockText(left)).setCustomContentView(content).setCustomBigContentView(expanded)
            .setStyle(Notification.DecoratedCustomViewStyle()).setContentIntent(open()).setShowWhen(false)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_STOPWATCH).build()
    }
    override fun onCreate() {
        super.onCreate(); state=Session(this)
        notifications.createNotificationChannel(NotificationChannel("workout","운동 타이머",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?,flags:Int,startId:Int):Int {
        if (!state.active) {stopSelf();return START_NOT_STICKY}
        if (intent?.action == SKIP_REST) {
            intent.data?.lastPathSegment?.toLongOrNull()?.let { state.skipRest(it, SystemClock.elapsedRealtime()) }
        }
        startForeground(1,notification(SystemClock.elapsedRealtime()))
        if(!registered) {
            val filter=IntentFilter().apply {addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT)}
            registerReceiver(events,filter)
            registered=true
            val now=SystemClock.elapsedRealtime()
            if(!getSystemService(PowerManager::class.java).isInteractive) state.lock(now)
            else if(!getSystemService(KeyguardManager::class.java).isKeyguardLocked) state.unlock(now)
        }
        refresh();return START_STICKY
    }
    override fun onDestroy() {
        handler.removeCallbacks(tick);if(registered) unregisterReceiver(events)
        if (restWakeLock.isHeld) restWakeLock.release()
        restOverlay.dismiss();notifications.cancel(2);stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
}
