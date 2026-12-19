package com.minigram.skydive.overlay

import android.app.UiAutomation
import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.minigram.skydive.MainActivity
import com.minigram.skydive.core.llm.AgentAction
import com.minigram.skydive.core.service.AccessibilityAgent
import com.minigram.skydive.core.settings.ActionSpeed
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real overlay windows and a real AccessibilityService gesture on the CI emulator. */
@RunWith(AndroidJUnit4::class)
class CursorInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }

    private fun member(name: String): Any? = FloatingCursor::class.java.getDeclaredField(name).let {
        it.isAccessible = true
        it.get(FloatingCursor)
    }

    @Test fun cursorMenuAndStationaryLongPressWork() {
        shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        var stopCount = 0
        try {
            assertTrue("Overlay app-op should be granted", Settings.canDrawOverlays(context))
            compose.runOnIdle {
                FloatingCursor.callbacks = object : FloatingCursor.Callbacks {
                    override fun onTalk() = Unit
                    override fun onStop() { stopCount++ }
                    override fun onHide() = FloatingCursor.dismiss()
                    override fun onOpenApp() = Unit
                    override fun onToggleBox() = Unit
                }
                FloatingCursor.reveal()
                FloatingCursor.show(context)
            }
            compose.runOnIdle {
                val cursor = member("cursorView") as View
                assertTrue(cursor.isAttachedToWindow)
                cursor.performClick()
            }
            compose.runOnIdle {
                val cursor = member("cursorView") as View
                val menu = member("menuView") as LinearLayout
                assertTrue(menu.isAttachedToWindow)
                menu.getChildAt(1).performClick() // STOP
                assertEquals(1, stopCount)
                assertEquals(null, member("menuView"))
                cursor.performClick()
                assertNotNull(member("menuView"))
                cursor.performClick() // close menu
                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
                cursor.dispatchTouchEvent(down)
                down.recycle()
            }
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 300)
            compose.runOnIdle {
                assertEquals("Holding still must trigger stop", 2, stopCount)
                val cursor = member("cursorView") as View
                val now = SystemClock.uptimeMillis()
                val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 10f, 10f, 0)
                cursor.dispatchTouchEvent(up)
                up.recycle()
                assertEquals(null, member("menuView"))
            }
        } finally {
            compose.runOnIdle { FloatingCursor.hide(); FloatingCursor.callbacks = null }
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW default")
        }
    }

    @Test fun accessibilityGestureActuallyTapsTheApp() {
        val oldServices = shell("settings get secure enabled_accessibility_services")
        val oldEnabled = shell("settings get secure accessibility_enabled")
        val component = "${context.packageName}/com.minigram.skydive.core.service.AccessibilityAgent"
        val combined = if (oldServices.isBlank() || oldServices == "null") component else "$oldServices:$component"
        val executor = Executors.newSingleThreadExecutor()
        try {
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
            shell("settings put secure enabled_accessibility_services $combined")
            shell("settings put secure accessibility_enabled 1")
            compose.waitUntil(10_000) { AccessibilityAgent.instance != null }
            val node = compose.onNodeWithText("Log").fetchSemanticsNode()
            val bounds = node.boundsInWindow
            val location = IntArray(2)
            compose.runOnIdle { compose.activity.window.decorView.getLocationOnScreen(location) }
            val metrics = context.resources.displayMetrics
            val x = (bounds.center.x + location[0]) / metrics.widthPixels
            val y = (bounds.center.y + location[1]) / metrics.heightPixels
            val result = executor.submit<AccessibilityAgent.StepResult> {
                AccessibilityAgent.instance!!.execute(AgentAction("tap", x = x, y = y), ActionSpeed.FAST, true)
            }.get(5, TimeUnit.SECONDS)
            assertTrue("Gesture must complete: ${result.detail}", result.ok)
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithText("Activity Log").assertIsDisplayed() }.isSuccess
            }
        } finally {
            executor.shutdownNow()
            ActionCursor.hide()
            if (oldServices == "null" || oldServices.isBlank()) shell("settings delete secure enabled_accessibility_services")
            else shell("settings put secure enabled_accessibility_services $oldServices")
            if (oldEnabled == "null" || oldEnabled.isBlank()) shell("settings delete secure accessibility_enabled")
            else shell("settings put secure accessibility_enabled $oldEnabled")
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW default")
        }
    }
}
