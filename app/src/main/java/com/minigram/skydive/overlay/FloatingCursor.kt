package com.minigram.skydive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * A draggable neon cursor that floats above other apps (SYSTEM_ALERT_WINDOW),
 * so SkyDive can be triggered without switching back to its own window.
 *
 * - Drag anywhere to move it.
 * - Tap → neon mini-menu: TALK / STOP / HIDE.
 * - Long-press (~500 ms) → instant STOP.
 */
object FloatingCursor {

    interface Callbacks {
        fun onTalk()
        fun onStop()
        fun onHide()
        fun onOpenApp()
        fun onToggleBox()
    }

    @Volatile var callbacks: Callbacks? = null

    @Volatile
    private var userHidden = false
    private var windowManager: WindowManager? = null
    private var cursorView: CursorArrowView? = null
    private var menuView: LinearLayout? = null
    private var cursorParams: WindowManager.LayoutParams? = null

    val isShowing: Boolean get() = cursorView != null

    /** User pressed HIDE — stays away until the next explicit session start ([reveal]). */
    fun dismiss() {
        userHidden = true
        hide()
    }

    /** Clear a user dismissal (mic toggled on / app reopened). */
    fun reveal() {
        userHidden = false
    }

    fun show(context: Context) {
        if (userHidden) return
        if (cursorView != null) return
        if (!Settings.canDrawOverlays(context)) return
        val app = context.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val sizePx = dp(app, 54f).toInt()
        val params = WindowManager.LayoutParams(
            sizePx, sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(app, 24f).toInt()
            y = dp(app, 220f).toInt()
        }

        val view = CursorArrowView(app)
        view.onTap = { toggleMenu(app) }
        var dragStartX = 0
        var dragStartY = 0
        view.onDragStart = { dragStartX = params.x; dragStartY = params.y }
        view.onDrag = { dx, dy ->
            // Preserve the grab offset and use current dimensions after rotation.
            val screenW = app.resources.displayMetrics.widthPixels
            val screenH = app.resources.displayMetrics.heightPixels
            params.x = (dragStartX + dx).toInt().coerceIn(0, (screenW - sizePx).coerceAtLeast(0))
            params.y = (dragStartY + dy).toInt().coerceIn(0, (screenH - sizePx).coerceAtLeast(0))
            try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
            // Keep an open menu glued to the cursor.
            menuView?.let { menu ->
                (menu.layoutParams as? WindowManager.LayoutParams)?.let { mp ->
                    positionMenu(app, params, menu, mp)
                    try { wm.updateViewLayout(menu, mp) } catch (_: Exception) {}
                }
            }
        }
        view.onLongPress = { callbacks?.onStop() }

        try {
            wm.addView(view, params)
            windowManager = wm
            cursorView = view
            cursorParams = params
        } catch (_: Exception) {
            // Overlay granted race — next reconcile() retries.
        }
    }

    fun hide() {
        val wm = windowManager ?: return
        menuView?.let { runCatching { wm.removeView(it) } }
        cursorView?.let { runCatching { wm.removeView(it) } }
        menuView = null
        cursorView = null
        cursorParams = null
        windowManager = null
    }

    private fun toggleMenu(context: Context) {
        val wm = windowManager ?: return
        val existing = menuView
        if (existing != null) {
            runCatching { wm.removeView(existing) }
            menuView = null
            return
        }
        val app = context.applicationContext
        val anchor = cursorParams ?: return

        val menu = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(app, 4f).toInt(), dp(app, 4f).toInt(), dp(app, 4f).toInt(), dp(app, 4f).toInt())
            val bg = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(app, 12f)
                setColor(Color.parseColor("#E6150A22"))
                setStroke(dp(app, 1.5f).toInt(), Color.parseColor("#00F0FF"))
            }
            background = bg
        }

        fun item(label: String, tint: String, onClick: () -> Unit): TextView =
            TextView(app).apply {
                text = label
                setTextColor(Color.parseColor(tint))
                textSize = 13f
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding(dp(app, 14f).toInt(), dp(app, 9f).toInt(), dp(app, 14f).toInt(), dp(app, 9f).toInt())
                setOnClickListener {
                    // Remove the overlay container, not this child TextView.
                    menuView = null
                    runCatching { wm.removeView(menu) }
                    onClick()
                }
            }

        menu.addView(item("TALK", "#FF2E9A") { callbacks?.onTalk() })
        menu.addView(item("STOP", "#FFE31A") { callbacks?.onStop() })
        menu.addView(item("BOX", "#B26BFF") { callbacks?.onToggleBox() })
        menu.addView(item("HIDE", "#00F0FF") { callbacks?.onHide() })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = anchor.x + dp(app, 54f).toInt()
            y = anchor.y
        }
        try {
            wm.addView(menu, params)
            menuView = menu
            positionMenu(app, anchor, menu, params)
            wm.updateViewLayout(menu, params)
        } catch (_: Exception) {
        }
    }

    private fun positionMenu(context: Context, anchor: WindowManager.LayoutParams, menu: View, params: WindowManager.LayoutParams) {
        menu.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val dm = context.resources.displayMetrics
        val right = anchor.x + anchor.width + dp(context, 8f).toInt()
        params.x = (if (right + menu.measuredWidth <= dm.widthPixels) right
            else anchor.x - menu.measuredWidth - dp(context, 8f).toInt())
            .coerceIn(0, (dm.widthPixels - menu.measuredWidth).coerceAtLeast(0))
        params.y = anchor.y.coerceIn(0, (dm.heightPixels - menu.measuredHeight).coerceAtLeast(0))
    }

    private fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    // -----------------------------------------------------------------------------------------

    /** Classic arrow pointer, neon-filled with a cyan outline and magenta glow. */
    private class CursorArrowView(context: Context) : View(context) {
        var onTap: (() -> Unit)? = null
        var onDragStart: (() -> Unit)? = null
        var onDrag: ((Float, Float) -> Unit)? = null
        var onLongPress: (() -> Unit)? = null

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2E9A")
            style = Paint.Style.FILL
            setShadowLayer(14f, 0f, 0f, Color.parseColor("#66FF2E9A"))
        }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00F0FF")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val path = Path()

        private var downX = 0f
        private var downY = 0f
        private var dragged = false
        private var longFired = false
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val longPress = Runnable {
            if (!dragged) {
                longFired = true
                onLongPress?.invoke()
            }
        }

        init {
            // Shadows require a software layer.
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            path.reset()
            val sx = w / 100f
            val sy = h / 100f
            path.moveTo(6f * sx, 4f * sy)
            path.lineTo(6f * sx, 78f * sy)
            path.lineTo(25f * sx, 60f * sy)
            path.lineTo(38f * sx, 92f * sy)
            path.lineTo(52f * sx, 86f * sy)
            path.lineTo(39f * sx, 55f * sy)
            path.lineTo(64f * sx, 55f * sy)
            path.close()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragged = false
                    longFired = false
                    onDragStart?.invoke()
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragged && hypot(dx, dy) > touchSlop) {
                        dragged = true
                        removeCallbacks(longPress)
                    }
                    if (dragged) onDrag?.invoke(dx, dy)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    if (!dragged && !longFired) {
                        performClick()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(longPress)
            super.onDetachedFromWindow()
        }

        override fun performClick(): Boolean {
            super.performClick()
            onTap?.invoke()
            return true
        }
    }
}
