package com.minigram.skydive.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/**
 * The floating **result box**: a small overlay panel that shows what SkyDive just did
 * and any SUGGESTIONS the model offered — each one tappable to run it immediately.
 *
 * - Drag by the header, resize from the bottom-right corner handle.
 * - Appears after every completed turn (when overlay permission is granted);
 *   dismissed with ✕ until the next turn brings it back with fresh content.
 */
object TaskBox {

    interface Callbacks {
        fun onSuggestion(text: String)
    }

    data class Content(val summary: String, val suggestions: List<String>)

    private const val MIN_W_DP = 220
    private const val MIN_H_DP = 140

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var summaryView: TextView? = null
    private var suggestLabel: TextView? = null
    private var suggestContainer: LinearLayout? = null

    @Volatile
    private var callbacks: Callbacks? = null
    private var lastContent: Content? = null

    val isShowing: Boolean get() = root != null

    fun setCallbacks(cb: Callbacks) {
        callbacks = cb
    }

    fun show(context: Context) {
        mainHandler.post { showInternal(context.applicationContext) }
    }

    fun update(content: Content) {
        lastContent = content
        mainHandler.post { render() }
    }

    fun hide() {
        mainHandler.post { removeInternal() }
    }

    /** Show with the most recent content (cursor-menu BOX toggle). */
    fun showLast(context: Context) {
        show(context)
    }

    // -----------------------------------------------------------------------------------------
    // Window
    // -----------------------------------------------------------------------------------------

    private fun showInternal(context: Context) {
        if (!Settings.canDrawOverlays(context)) return
        if (root != null) {
            render()
            return
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = context.resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val width = min((300 * dm.density).toInt(), screenW - (24 * dm.density).toInt())
        val height = min((260 * dm.density).toInt(), (screenH * 2 / 3))

        val p = WindowManager.LayoutParams(
            width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - width - (12 * dm.density).toInt()
            y = screenH / 4
        }

        val container = buildContainer(context, dm, p, wm)
        val handle = buildResizeHandle(context, dm, p, wm)

        val frame = FrameLayout(context).apply {
            addView(
                container,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
            addView(
                handle,
                FrameLayout.LayoutParams(dp(dm.density, 20f), dp(dm.density, 20f)).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                },
            )
        }

        try {
            wm.addView(frame, p)
            windowManager = wm
            root = frame
            params = p
            render()
        } catch (t: Throwable) {
            root = null
            params = null
        }
    }

    private fun removeInternal() {
        val wm = windowManager ?: return
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        params = null
        summaryView = null
        suggestLabel = null
        suggestContainer = null
        windowManager = null
    }

    // -----------------------------------------------------------------------------------------
    // Views
    // -----------------------------------------------------------------------------------------

    private fun buildContainer(
        context: Context,
        dm: android.util.DisplayMetrics,
        p: WindowManager.LayoutParams,
        wm: WindowManager,
    ): LinearLayout {
        val density = dm.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(density, 14f).toFloat()
                setColor(Color.parseColor("#F2150A22"))
                setStroke(dp(density, 1.5f).toInt(), Color.parseColor("#00F0FF"))
            }
        }

        // Header: drag to move, ✕ to dismiss until the next turn.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(density, 12f), dp(density, 8f), dp(density, 8f), dp(density, 6f))
            setBackgroundColor(Color.parseColor("#3300F0FF"))
        }
        header.addView(TextView(context).apply {
            text = "SkyDive"
            setTextColor(Color.parseColor("#00F0FF"))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
        })
        header.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        header.addView(TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#FF2E9A"))
            textSize = 16f
            setPadding(dp(density, 10f), 0, dp(density, 6f), 0)
            setOnClickListener { hide() }
        })
        header.setOnTouchListener(dragListener(p, wm, dm))
        container.addView(header, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        // Body: summary + tappable suggestion chips, scrollable when resized small.
        val scroll = ScrollView(context).apply { isFillViewport = true }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(density, 12f), dp(density, 8f), dp(density, 12f), dp(density, 12f))
        }

        summaryView = TextView(context).apply {
            setTextColor(Color.parseColor("#F2E9FF"))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        body.addView(summaryView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        suggestLabel = TextView(context).apply {
            text = "SUGGESTIONS — tap to run"
            setTextColor(Color.parseColor("#B26BFF"))
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(0, dp(density, 10f), 0, dp(density, 4f))
        }
        body.addView(suggestLabel)

        suggestContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(suggestContainer)

        scroll.addView(body, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        container.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
        return container
    }

    private fun buildResizeHandle(
        context: Context,
        dm: android.util.DisplayMetrics,
        p: WindowManager.LayoutParams,
        wm: WindowManager,
    ): View {
        val density = dm.density
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(density, 4f).toFloat()
                setColor(Color.parseColor("#6600F0FF"))
                setStroke(dp(density, 1f).toInt(), Color.parseColor("#00F0FF"))
            }
        }
        handle.setOnTouchListener(resizeListener(p, wm, dm))
        return handle
    }

    private fun render() {
        val container = root ?: return
        val content = lastContent
        summaryView?.text = when {
            content == null -> "Listening… ask me anything."
            content.summary.isNotBlank() -> content.summary
            else -> "Done."
        }
        val suggestions = content?.suggestions ?: emptyList()
        suggestLabel?.visibility = if (suggestions.isEmpty()) View.GONE else View.VISIBLE
        suggestContainer?.removeAllViews()
        if (suggestions.isNotEmpty()) {
            val ctx = container.context
            val density = ctx.resources.displayMetrics.density
            suggestions.forEach { text ->
                val chip = TextView(ctx).apply {
                    this.text = "→ $text"
                    setTextColor(Color.parseColor("#00F0FF"))
                    textSize = 13f
                    typeface = android.graphics.Typeface.MONOSPACE
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(density, 10f).toFloat()
                        setColor(Color.parseColor("#CC0A0410"))
                        setStroke(dp(density, 1f).toInt(), Color.parseColor("#B26BFF"))
                    }
                    setPadding(dp(density, 12f), dp(density, 8f), dp(density, 12f), dp(density, 8f))
                    setOnClickListener { callbacks?.onSuggestion(text.removePrefix("→ ")) }
                }
                suggestContainer?.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(density, 6f) })
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Drag + resize
    // -----------------------------------------------------------------------------------------

    private fun dragListener(
        p: WindowManager.LayoutParams,
        wm: WindowManager,
        dm: android.util.DisplayMetrics,
    ): View.OnTouchListener {
        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        return View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originX = p.x
                    originY = p.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val nx = originX + (event.rawX - startX).toInt()
                    val ny = originY + (event.rawY - startY).toInt()
                    p.x = nx.coerceIn(0, max(0, dm.widthPixels - p.width))
                    p.y = ny.coerceIn(0, max(0, dm.heightPixels - p.height))
                    root?.let { runCatching { wm.updateViewLayout(it, p) } }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun resizeListener(
        p: WindowManager.LayoutParams,
        wm: WindowManager,
        dm: android.util.DisplayMetrics,
    ): View.OnTouchListener {
        var startX = 0f
        var startY = 0f
        var originW = 0
        var originH = 0
        return View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originW = p.width
                    originH = p.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val density = dm.density
                    val minW = dp(density, MIN_W_DP.toFloat())
                    val minH = dp(density, MIN_H_DP.toFloat())
                    p.width = (originW + (event.rawX - startX).toInt()).coerceIn(minW, dm.widthPixels - 8)
                    p.height = (originH + (event.rawY - startY).toInt()).coerceIn(minH, dm.heightPixels - 8)
                    root?.let { runCatching { wm.updateViewLayout(it, p) } }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(density: Float, value: Float): Int = (value * density).toInt()

}
