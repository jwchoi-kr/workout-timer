package kr.tempo.workout

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import kotlin.math.min

/** One transient, touch-consuming window for the end of a rest interval. */
internal class RestOverlay(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var visible: View? = null
    private var timeout: Runnable? = null

    fun show(elapsed: String, onPresented: () -> Unit, onFinished: () -> Unit) {
        if (visible != null || !Settings.canDrawOverlays(context)) return
        val card = RestCard(context, elapsed).apply {
            contentDescription = "다음 세트. 전체 운동 시간 $elapsed"
            isClickable = true
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT
        ).apply {
            windowAnimations = R.style.RestOverlayWindowAnimation
            gravity = Gravity.CENTER
            title = "Tempo Rest Complete"
        }
        try {
            windows.addView(card, params)
        } catch (_: WindowManager.BadTokenException) {
            return
        } catch (_: SecurityException) {
            return
        }
        visible = card
        val presented = Runnable {
            if (visible !== card) return@Runnable
            val end = Runnable {
                if (visible === card) {
                    dismiss()
                    onFinished()
                }
            }
            timeout = end
            handler.postDelayed(end, 5000)
            onPresented()
        }
        card.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                card.viewTreeObserver.removeOnPreDrawListener(this)
                if (Build.VERSION.SDK_INT >= 29 && card.isHardwareAccelerated) {
                    card.viewTreeObserver.registerFrameCommitCallback(presented)
                } else {
                    card.postOnAnimation(presented)
                }
                return true
            }
        })
    }

    fun dismiss() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        visible?.let {
            windows.removeViewImmediate(it)
        }
        visible = null
    }
}

private class RestCard(context: Context, private val elapsed: String) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logo = requireNotNull(context.getDrawable(R.drawable.orbit)).apply { setBounds(-43,-118,-23,-98) }
    private val lavender = Color.rgb(208,191,255)
    private val marks = Color.rgb(188,166,235)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0x70121017)
        val unit = min(min(width / 390f, height / 340f), resources.displayMetrics.density * 1.18f)
        canvas.save()
        canvas.translate(width * .5f, height * .5f)
        canvas.scale(unit, unit)
        paint.color = Color.rgb(36,33,41)
        canvas.drawRoundRect(-145f,-144f,145f,144f,32f,32f,paint)
        logo.draw(canvas)
        text(canvas,"Tempo",1f,-107f,15f,lavender,bold)
        canvas.save()
        canvas.translate(0f,-6f)
        paint.color = marks
        paint.strokeWidth = 2f
        for (i in 0 until 60) {
            canvas.drawLine(0f,-71f,0f,-77f,paint)
            canvas.rotate(6f)
        }
        canvas.restore()
        text(canvas,"다음 세트",0f,-6f,29f,Color.rgb(250,247,255),bold)
        text(canvas,"전체 운동   $elapsed",0f,103f,15f,Color.rgb(205,198,213),Typeface.DEFAULT)
        canvas.restore()
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float, tint: Int, font: Typeface) {
        paint.color = tint
        paint.typeface = font
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(value,x,y-(paint.ascent()+paint.descent())/2,paint)
    }
}
