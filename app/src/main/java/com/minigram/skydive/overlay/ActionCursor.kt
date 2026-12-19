package com.minigram.skydive.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator

/** Passive overlay that follows real, dispatched accessibility gestures; never receives touch. */
internal object ActionCursor {
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var wm: WindowManager? = null
    private var animator: ValueAnimator? = null
    private val hideTask = Runnable { hideOnMain() }

    fun showGesture(context: Context, x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) {
        val app = context.applicationContext
        handler.post {
            if (!Settings.canDrawOverlays(app)) return@post
            hideOnMain()
            val manager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val size = (32 * app.resources.displayMetrics.density).toInt().coerceAtLeast(1)
            val marker = object : View(app) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(0, 240, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = 3 * resources.displayMetrics.density
                }
                override fun onDraw(canvas: Canvas) {
                    canvas.drawCircle(width / 2f, height / 2f, width * 0.34f, paint)
                    canvas.drawCircle(width / 2f, height / 2f, width * 0.08f, paint)
                }
            }
            val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.START
                // Android 12+ only permits touch-through from sufficiently translucent overlays.
                alpha = 0.65f
                x = (x1 - size / 2f).toInt()
                y = (y1 - size / 2f).toInt()
            }
            try {
                manager.addView(marker, params)
                view = marker
                wm = manager
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    this.duration = duration.coerceAtLeast(60)
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val t = it.animatedFraction
                        params.x = (x1 + (x2 - x1) * t - size / 2f).toInt()
                        params.y = (y1 + (y2 - y1) * t - size / 2f).toInt()
                        runCatching { manager.updateViewLayout(marker, params) }
                    }
                    start()
                }
                handler.postDelayed(hideTask, duration + 350)
            } catch (_: Exception) {
                hideOnMain()
            }
        }
    }

    fun hide() { handler.post { hideOnMain() } }

    private fun hideOnMain() {
        handler.removeCallbacks(hideTask)
        animator?.cancel()
        animator = null
        val oldView = view
        val oldWm = wm
        view = null
        wm = null
        if (oldView != null && oldWm != null) runCatching { oldWm.removeView(oldView) }
    }
}
