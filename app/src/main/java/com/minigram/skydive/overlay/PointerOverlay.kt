package com.minigram.skydive.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator

/**
 * Skydive's "point at it" guide mode: a translucent pulsing marker drawn over whatever is
 * on screen for a few seconds — no action taken, just "look here". Requires the
 * Display-over-other-apps permission (SYSTEM_ALERT_WINDOW), granted manually in Settings.
 */
object PointerOverlay {

    private const val AUTO_HIDE_MS = 5_000L

    private var marker: View? = null
    private var windowManager: WindowManager? = null
    private var animator: ValueAnimator? = null
    private var autoHide: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    fun show(context: Context, normalizedX: Float, normalizedY: Float): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val app = context.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        hide()

        val metrics = app.resources.displayMetrics
        val size = (72 * metrics.density).roundToIntSafe()
        val cx = (normalizedX.coerceIn(0f, 1f) * metrics.widthPixels).roundToIntSafe()
        val cy = (normalizedY.coerceIn(0f, 1f) * metrics.heightPixels).roundToIntSafe()

        val view = View(app).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC4FD1C5"))
                setStroke((4 * metrics.density).roundToIntSafe(), Color.parseColor("#EEFFFFFF"))
            }
            elevation = 12f
            alpha = 1f
        }

        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cx - size / 2
            y = cy - size / 2
        }

        try {
            wm.addView(view, params)
        } catch (t: Throwable) {
            return false
        }

        marker = view
        windowManager = wm
        animator = ValueAnimator.ofFloat(0.45f, 1f).apply {
            duration = 550
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { view.alpha = it.animatedValue as Float }
            start()
        }
        view.setOnClickListener { hide() }

        val hideRunnable = Runnable { hide() }
        autoHide = hideRunnable
        handler.postDelayed(hideRunnable, AUTO_HIDE_MS)
        return true
    }

    fun hide() {
        autoHide?.let { handler.removeCallbacks(it) }
        autoHide = null
        animator?.cancel()
        animator = null
        val v = marker
        val wm = windowManager
        marker = null
        windowManager = null
        if (v != null && wm != null) {
            try {
                wm.removeView(v)
            } catch (t: Throwable) {
                /* ignore */
            }
        }
    }

    private fun Float.roundToIntSafe(): Int = kotlin.math.round(this).toInt()
    private fun Int.roundToIntSafe(): Int = this
}
