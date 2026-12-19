package com.minigram.skydive.core.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.minigram.skydive.core.llm.AgentAction
import com.minigram.skydive.core.settings.ActionSpeed
import com.minigram.skydive.overlay.ActionCursor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Skydive's "hands" and cheap "eyes": the one Android API that lets a normal (non-root,
 * non-ADB) app read any window's content tree and dispatch real taps/swipes/typing.
 *
 * The engine calls [captureTree] before every turn (numbered `[@ref]` lines the model
 * addresses actions by), and [execute] to carry out each parsed action. A per-capture
 * ref→bounds map lets taps be *re-validated* against a fresh read of the screen first:
 * if the screen moved, the action fails loudly instead of tapping the wrong place.
 */
class AccessibilityAgent : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AccessibilityAgent? = null
            private set

        /** True when our accessibility service is enabled in system settings. */
        fun isEnabled(context: Context): Boolean {
            val expected = android.content.ComponentName(context, AccessibilityAgent::class.java)
                .flattenToString()
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        private const val MAX_NODES = 180
        private const val MAX_DEPTH = 14
        private const val MAX_WINDOWS = 3
    }

    data class StepResult(val ok: Boolean, val detail: String)

    private var refMap: Map<Int, Rect> = emptyMap()

    /** Label per ref from the capture the model saw — used to re-validate refs mid-chain. */
    private var refLabels: Map<Int, String> = emptyMap()
    private var capturedPackages: List<String> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    // -----------------------------------------------------------------------------------------
    // Perception
    // -----------------------------------------------------------------------------------------

    /** `package/activity` of the top external window (our own UI is never shown to the model). */
    fun currentApp(): String {
        val root = targetRoot() ?: return "unknown"
        return "${root.packageName ?: "?"} / ${root.className ?: "?"}"
    }

    /** Label from the snapshot the model saw, for the approval prompt. */
    fun capturedLabel(ref: Int): String? = refLabels[ref]?.takeIf { it.isNotBlank() }

    /**
     * Numbered, compressed dump of every important on-screen element:
     * `[@3] Button "Search" click focus (540,100,200,80)`.
     */
    fun captureTree(): String? {
        val windows = externalWindows()
        if (windows.isEmpty()) {
            refMap = emptyMap()
            refLabels = emptyMap()
            capturedPackages = emptyList()
            return null
        }
        val sb = StringBuilder()
        val map = HashMap<Int, Rect>()
        val labels = HashMap<Int, String>()
        val seen = HashSet<String>()
        var ref = 0
        windows.forEachIndexed { index, window ->
            val root = window.root ?: return@forEachIndexed
            if (index == 0) {
                sb.append("APP: ${root.packageName ?: "?"} / ${root.className ?: "?"}\n")
            }
            sb.append("WINDOW ${index + 1}:\n")
            ref = walk(root, 0, sb, map, labels, seen, ref)
        }
        refMap = map
        refLabels = labels
        capturedPackages = windows.map { it.root?.packageName?.toString().orEmpty() }
        return if (sb.isBlank()) null else sb.toString().trimEnd()
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        sb: StringBuilder,
        map: MutableMap<Int, Rect>,
        labels: MutableMap<Int, String>,
        seen: MutableSet<String>,
        startRef: Int,
    ): Int {
        var ref = startRef
        if (depth > MAX_DEPTH || ref >= MAX_NODES) return ref
        val visible = try {
            node.isVisibleToUser
        } catch (t: Throwable) {
            true
        }
        // Invisible subtree: children are invisible too — skip the whole branch (big speed win).
        if (!visible) return ref

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = try {
            node.hintText?.toString()?.trim().orEmpty()
        } catch (t: Throwable) {
            ""
        }
        // Never transmit password field contents, even if an app exposes them as text.
        val label = if (node.isPassword) "[password field]" else text.ifBlank { desc }.ifBlank { hint }
        val interactive = node.isClickable || node.isLongClickable || node.isEditable ||
            node.isCheckable || node.isScrollable
        val important = interactive || (node.isFocusable && label.isNotBlank()) || label.isNotBlank()
        if (important) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (!bounds.isEmpty) {
                // Duplicate labels at identical bounds (parent + child wrappers) waste budget.
                val key = "$label@${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
                val fresh = seen.add(key)
                // Past 80% of the budget only real controls earn a ref — decorative text
                // at the bottom of a long page can never starve the buttons.
                val budgetOk = ref < MAX_NODES * 4 / 5 || interactive
                if (fresh && budgetOk) {
                    ref++
                    map[ref] = Rect(bounds)
                    labels[ref] = label.take(80)
                    val flags = buildString {
                        if (node.isClickable) append("click ")
                        if (node.isLongClickable) append("long ")
                        if (node.isEditable) append("edit ")
                        if (node.isScrollable) append("scroll ")
                        if (node.isCheckable) append(if (node.isChecked) "checked " else "check ")
                        if (node.isFocusable) append("focus ")
                        if (node.isPassword) append("pwd ")
                        if (node.isDismissable) append("dismiss ")
                        if (node.isSelected) append("selected ")
                        if (!node.isEnabled) append("disabled ")
                    }.trim()
                    val shortLabel = label.take(60).replace('\n', ' ').replace('"', '\'')
                    val type = node.className?.toString()?.substringAfterLast('.') ?: "Node"
                    sb.append("[@$ref] $type \"$shortLabel\" $flags (${bounds.left},${bounds.top},${bounds.width()},${bounds.height()})\n")
                }
            }
        }
        for (i in 0 until node.childCount) {
            if (ref >= MAX_NODES) break
            val child = try {
                node.getChild(i)
            } catch (t: Throwable) {
                null
            } ?: continue
            ref = walk(child, depth + 1, sb, map, labels, seen, ref)
        }
        return ref
    }

    /** Windows we are allowed to perceive: active, not our own app, topmost first. */
    private fun externalWindows(): List<AccessibilityWindowInfo> {
        val all = try {
            windows ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
        val active = all.filter { it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val external = active.filter { w ->
            try {
                w.root?.packageName?.toString() != packageName
            } catch (t: Throwable) {
                false
            }
        }
        val ordered = external.sortedByDescending { it.layer }
        return if (ordered.isNotEmpty()) ordered.take(MAX_WINDOWS) else active.take(1)
    }

    private fun targetRoot(): AccessibilityNodeInfo? =
        externalWindows().firstNotNullOfOrNull { it.root } ?: rootInActiveWindow

    // -----------------------------------------------------------------------------------------
    // Action execution
    // -----------------------------------------------------------------------------------------

    fun execute(action: AgentAction, speed: ActionSpeed, showCursor: Boolean = false): StepResult = try {
        when (action.type) {
            "tap" -> tapLike(action, longPress = false, showCursor = showCursor)
            "long_press" -> tapLike(action, longPress = true, showCursor = showCursor)
            "swipe" -> swipe(action, showCursor)
            "scroll" -> scroll(action.direction ?: "down", showCursor)
            "back" -> global(GLOBAL_ACTION_BACK, "back")
            "home" -> global(GLOBAL_ACTION_HOME, "home")
            "recents" -> global(GLOBAL_ACTION_RECENTS, "recents")
            "notifications" -> global(GLOBAL_ACTION_NOTIFICATIONS, "notifications")
            "open_app" -> openApp(action.pkg.orEmpty())
            "type_text" -> typeIntoFocused(action.text.orEmpty())
            "set_text" -> setTextAtRef(action.ref, action.text.orEmpty())
            else -> StepResult(false, "unknown action ${action.type}")
        }
    } catch (t: Throwable) {
        StepResult(false, "${action.type} failed: ${t.message ?: "error"}")
    }

    private fun tapLike(action: AgentAction, longPress: Boolean, showCursor: Boolean): StepResult {
        val (px, py) = resolvePoint(action) ?: return StepResult(false, "element no longer on screen")
        val path = Path().apply {
            moveTo(px.toFloat(), py.toFloat())
            // GestureDescription strokes need at least one segment — a 0.02px nudge
            // keeps a single-point tap valid.
            lineTo(px.toFloat() + 0.02f, py.toFloat() + 0.02f)
        }
        val duration = if (longPress) 700L else 60L
        val ok = dispatchPath(path, duration, px.toFloat(), py.toFloat(), px.toFloat(), py.toFloat(), showCursor)
        return if (ok) StepResult(true, "ok") else StepResult(false, "gesture rejected")
    }

    /** ref → fresh re-validation → center; else normalized coordinates. */
    private fun resolvePoint(action: AgentAction): Pair<Int, Int>? {
        val ref = action.ref
        if (ref != null) {
            val bounds = refMap[ref] ?: return null
            val oldLabel = refLabels[ref].orEmpty()
            // Re-read the screen: if the element moved, vanished or the number now
            // belongs to something else, abort loudly instead of tapping a stranger.
            val freshRefs = refreshRefs() ?: return null
            if (!stillMatches(oldLabel, bounds, ref, freshRefs)) return null
            val fresh = freshRefs.first[ref] ?: return null
            return fresh.centerX() to fresh.centerY()
        }
        val x = action.x ?: return null
        val y = action.y ?: return null
        if (!ReferenceSafety.validCoordinate(x) || !ReferenceSafety.validCoordinate(y)) return null
        return (x * (screenW() - 1)).roundToInt() to (y * (screenH() - 1)).roundToInt()
    }

    private fun refreshRefs(): Pair<Map<Int, Rect>, Map<Int, String>>? {
        val windows = externalWindows()
        if (windows.isEmpty() || windows.map { it.root?.packageName?.toString().orEmpty() } != capturedPackages) return null
        val map = HashMap<Int, Rect>()
        val labels = HashMap<Int, String>()
        val seen = HashSet<String>()
        var ref = 0
        val sb = StringBuilder()
        windows.forEach { w ->
            val root = w.root ?: return@forEach
            ref = walk(root, 0, sb, map, labels, seen, ref)
        }
        return map to labels
    }

    /**
     * After a re-capture, ref numbers are reassigned from scratch — the same number can
     * point at a completely different element once the screen changed. Accept the tap only
     * when the label and position still match the element the model planned around.
     */
    private fun stillMatches(oldLabel: String, oldBounds: Rect, ref: Int, freshRefs: Pair<Map<Int, Rect>, Map<Int, String>>): Boolean {
        val fresh = freshRefs.first[ref] ?: return false
        // Both identity and position must match: labels alone are often duplicated.
        return ReferenceSafety.matches(oldLabel, freshRefs.second[ref], oldBounds.left, oldBounds.top,
            oldBounds.right, oldBounds.bottom, fresh.centerX(), fresh.centerY())
    }

    private fun swipe(action: AgentAction, showCursor: Boolean): StepResult {
        val coords = listOf(action.x ?: 0.5f, action.y ?: 0.7f, action.toX ?: action.x ?: 0.5f, action.toY ?: 0.3f)
        if (coords.any { !ReferenceSafety.validCoordinate(it) }) return StepResult(false, "invalid swipe coordinates")
        val x1 = (action.x ?: 0.5f) * (screenW() - 1)
        val y1 = (action.y ?: 0.7f) * (screenH() - 1)
        val x2 = (action.toX ?: action.x ?: 0.5f) * (screenW() - 1)
        val y2 = (action.toY ?: 0.3f) * (screenH() - 1)
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val ok = dispatchPath(path, 350, x1, y1, x2, y2, showCursor)
        return if (ok) StepResult(true, "ok") else StepResult(false, "gesture rejected")
    }

    private fun scroll(direction: String, showCursor: Boolean): StepResult {
        if (!direction.equals("up", true) && !direction.equals("down", true))
            return StepResult(false, "invalid scroll direction")
        val action = if (direction.equals("up", true)) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        val scrollable = findScrollable()
        if (scrollable != null) {
            val ok = try {
                scrollable.performAction(action)
            } catch (t: Throwable) {
                false
            }
            if (ok) return StepResult(true, "ok")
        }
        // Gesture fallback: "down" = finger swipes up.
        val (fromY, toY) = if (direction.equals("up", true)) 0.3f to 0.7f else 0.7f to 0.3f
        val path = Path().apply {
            moveTo(screenW() * 0.5f, screenH() * fromY)
            lineTo(screenW() * 0.5f, screenH() * toY)
        }
        val ok = dispatchPath(path, 300, screenW() * 0.5f, screenH() * fromY,
            screenW() * 0.5f, screenH() * toY, showCursor)
        return if (ok) StepResult(true, "ok (gesture)") else StepResult(false, "scroll failed")
    }

    private fun findScrollable(): AccessibilityNodeInfo? {
        val root = targetRoot() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps = 0
        while (queue.isNotEmpty() && steps < 400) {
            steps++
            val n = queue.removeFirst()
            if (n.isScrollable && n.isVisibleToUser) return n
            for (i in 0 until n.childCount) {
                val c = try {
                    n.getChild(i)
                } catch (t: Throwable) {
                    null
                } ?: continue
                queue.add(c)
            }
        }
        return null
    }

    private fun global(action: Int, name: String): StepResult {
        val ok = performGlobalAction(action)
        return if (ok) StepResult(true, "ok") else StepResult(false, "$name rejected")
    }

    private fun openApp(spec: String): StepResult {
        if (spec.isBlank()) return StepResult(false, "no app given")
        val pm = packageManager
        var intent: Intent? = if (spec.contains('.')) pm.getLaunchIntentForPackage(spec) else null
        if (intent == null) {
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val launches = try {
                pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
            } catch (t: Throwable) {
                emptyList()
            }
            val lower = spec.lowercase()
            val byPkg = launches.firstOrNull { it.activityInfo.packageName.lowercase().contains(lower) }
            val byLabel = launches.firstOrNull {
                it.loadLabel(pm).toString().equals(spec, ignoreCase = true)
            } ?: launches.firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(lower)
            }
            val match = byPkg ?: byLabel
            if (match != null) {
                intent = Intent().setClassName(match.activityInfo.packageName, match.activityInfo.name)
            }
        }
        if (intent == null) return StepResult(false, "app not found: $spec")
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            StepResult(true, "ok")
        } catch (t: Throwable) {
            StepResult(false, "cannot launch $spec")
        }
    }

    private fun typeIntoFocused(text: String): StepResult {
        if (text.isEmpty()) return StepResult(false, "empty text")
        val root = targetRoot() ?: return StepResult(false, "no screen")
        val focused = try {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        } catch (t: Throwable) {
            null
        }
        val target = focused ?: findEditable(root)
            ?: return StepResult(false, "no text field — tap the field first")
        if (target.isPassword) return StepResult(false, "refusing to type into a password field")
        return setText(target, text)
    }

    private fun setTextAtRef(ref: Int?, text: String): StepResult {
        if (text.isEmpty()) return StepResult(false, "empty text")
        if (ref == null) return typeIntoFocused(text)
        val bounds = refMap[ref] ?: return StepResult(false, "element no longer on screen")
        val oldLabel = refLabels[ref].orEmpty()
        val freshRefs = refreshRefs() ?: return StepResult(false, "screen changed")
        if (!stillMatches(oldLabel, bounds, ref, freshRefs)) {
            return StepResult(false, "element changed on screen")
        }
        val fresh = freshRefs.first[ref] ?: return StepResult(false, "element no longer on screen")
        val node = findEditableAt(fresh)
            ?: return StepResult(false, "element is not a text field")
        if (node.isPassword) return StepResult(false, "refusing to type into a password field")
        return setText(node, text)
    }

    private fun setText(node: AccessibilityNodeInfo, text: String): StepResult {
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = try {
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (t: Throwable) {
            false
        }
        return if (ok) StepResult(true, "ok") else StepResult(false, "field rejected text")
    }

    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps = 0
        var last: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty() && steps < 400) {
            steps++
            val n = queue.removeFirst()
            if (n.isEditable && n.isVisibleToUser) {
                if (n.isFocused) return n
                last = n
            }
            for (i in 0 until n.childCount) {
                val c = try {
                    n.getChild(i)
                } catch (t: Throwable) {
                    null
                } ?: continue
                queue.add(c)
            }
        }
        return last
    }

    private fun findEditableAt(bounds: Rect): AccessibilityNodeInfo? {
        val root = targetRoot() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var steps = 0
        while (queue.isNotEmpty() && steps < 400) {
            steps++
            val n = queue.removeFirst()
            if (n.isEditable) {
                val b = Rect()
                n.getBoundsInScreen(b)
                if (b.intersects(bounds.left, bounds.top, bounds.right, bounds.bottom)) return n
            }
            for (i in 0 until n.childCount) {
                val c = try {
                    n.getChild(i)
                } catch (t: Throwable) {
                    null
                } ?: continue
                queue.add(c)
            }
        }
        return null
    }

    // -----------------------------------------------------------------------------------------
    // Gestures
    // -----------------------------------------------------------------------------------------

    private fun screenW(): Int = resources.displayMetrics.widthPixels
    private fun screenH(): Int = resources.displayMetrics.heightPixels

    private fun dispatchPath(path: Path, durationMs: Long, x1: Float, y1: Float, x2: Float, y2: Float, showCursor: Boolean): Boolean {
        // GestureDescription takes an android.graphics.Path via StrokeDescription directly.
        // Stroke duration drives the gesture — GestureDescription.Builder has no setDuration.
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        // Never block the main thread waiting for a main-thread gesture callback.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            val dispatched = dispatchGesture(gesture, null, null)
            if (dispatched && showCursor) ActionCursor.showGesture(this, x1, y1, x2, y2, durationMs)
            return dispatched
        }
        val latch = CountDownLatch(1)
        val completed = java.util.concurrent.atomic.AtomicBoolean(false)
        val dispatched = dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    completed.set(true)
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    latch.countDown()
                }
            },
            null
        )
        if (!dispatched) return false
        if (showCursor) ActionCursor.showGesture(this, x1, y1, x2, y2, durationMs)
        return try {
            latch.await(2, TimeUnit.SECONDS) && completed.get()
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
}
