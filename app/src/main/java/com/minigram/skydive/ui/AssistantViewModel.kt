package com.minigram.skydive.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.minigram.skydive.core.agent.AgentEngine
import com.minigram.skydive.core.llm.LlmClients
import com.minigram.skydive.core.service.AccessibilityAgent
import com.minigram.skydive.core.settings.AppSettings
import com.minigram.skydive.core.settings.SettingsRepository
import com.minigram.skydive.overlay.FloatingCursor
import com.minigram.skydive.overlay.TaskBox
import com.minigram.skydive.MainActivity
import com.minigram.skydive.service.AssistantService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val ACTIVE_PHASES = setOf(
    AgentEngine.Phase.THINKING,
    AgentEngine.Phase.CONFIRMING,
    AgentEngine.Phase.ACTING,
    AgentEngine.Phase.SPEAKING,
)

enum class Nav(val label: String) {
    ASSISTANT("Talk"),
    LOG("Log"),
    THEMES("Themes"),
    SETTINGS("Settings"),
}

/** Snapshot of everything the setup banner / permissions card shows. */
data class PermissionState(
    val mic: Boolean = false,
    val accessibility: Boolean = false,
    val overlay: Boolean = false,
    val notifications: Boolean = true,
    val key: Boolean = false,
) {
    /** Enough to run the core loop (screen vision degrades gracefully). */
    val ready: Boolean get() = mic && accessibility && key
}

class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context get() = getApplication<Application>()



    /** After every completed turn: refresh the result box with what we did. */
    private fun onTurnFinished(st: AgentEngine.EngineState) {
        if (!settings.value.taskBox || !_permissions.value.overlay) return
        val last = st.messages.lastOrNull {
            it.role == AgentEngine.Role.ASSISTANT && !it.streaming
        }
        val did = last?.steps.orEmpty()
            .joinToString("  ") { (if (it.ok) "✓ " else "✗ ") + it.label }
        val said = last?.text?.trim().orEmpty().take(240)
        val summary = listOf(said, if (did.isNotBlank()) "did: $did" else "")
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (summary.isBlank()) return
        TaskBox.update(TaskBox.Content(summary))
        TaskBox.show(context)
    }

    val state: StateFlow<AgentEngine.EngineState> = AgentEngine.state
    val settings: StateFlow<AppSettings> = SettingsRepository.get(context).settings

    private val _permissions = MutableStateFlow(PermissionState())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    private val _nav = MutableStateFlow(Nav.ASSISTANT)
    val nav: StateFlow<Nav> = _nav.asStateFlow()

    init {
        AgentEngine.ensureInitialized(context)
        viewModelScope.launch {
            var lastPhase = AgentEngine.state.value.phase
            AgentEngine.state.collect { st ->
                val finished = lastPhase in ACTIVE_PHASES &&
                    st.phase in setOf(AgentEngine.Phase.IDLE, AgentEngine.Phase.LISTENING)
                lastPhase = st.phase
                if (finished) onTurnFinished(st)
                if ((!settings.value.taskBox || !_permissions.value.overlay) && TaskBox.isShowing) {
                    TaskBox.hide()
                }
            }
        }
    }

    fun refreshPermissions() {
        val ctx = context
        val mic = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val a11y = AccessibilityAgent.instance != null
        val overlay = Settings.canDrawOverlays(ctx)
        val notif = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        _permissions.value = PermissionState(
            mic = mic,
            accessibility = a11y,
            overlay = overlay,
            notifications = notif,
            key = settings.value.keyConfigured,
        )
        reconcileFloatingCursor()
        ensureHandsFreeSession()
    }

    /**
     * Hands-free means the session exists whenever the mic can be used — not only after a
     * manual mic tap. Starts (or re-asserts) the foreground service; the service itself
     * honors the Hands-free setting when it calls [AgentEngine.startSession].
     */
    private fun ensureHandsFreeSession() {
        if (!settings.value.handsFree) return
        if (!_permissions.value.mic) return
        AssistantService.start(context)
    }

    // ---- Floating cursor (overlay outside the app) --------------------------------------------

    private val cursorCallbacks = object : FloatingCursor.Callbacks {
        override fun onTalk() {
            if (!permissions.value.mic) openApp()
            else if (!state.value.listening) startListening()
        }

        override fun onStop() {
            AgentEngine.stopAll()
        }

        override fun onHide() {
            // Dismiss for now — the setting stays on and the next session start brings it back.
            FloatingCursor.dismiss()
        }

        override fun onToggleBox() {
            if (TaskBox.isShowing) TaskBox.hide() else TaskBox.show(context)
        }

        override fun onOpenApp() {
            openApp()
        }
    }

    /** Show/hide the neon overlay cursor to match the setting and the permission state. */
    private fun reconcileFloatingCursor(force: Boolean = false) {
        if (settings.value.floatingCursor && Settings.canDrawOverlays(context)) {
            FloatingCursor.callbacks = cursorCallbacks
            if (force) FloatingCursor.reveal()
            FloatingCursor.show(context)
        } else {
            FloatingCursor.hide()
        }
    }

    fun openApp() {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    // ---- Session ------------------------------------------------------------------------------

    fun toggleListening() {
        if (state.value.listening) stopListening() else startListening()
    }

    fun startListening() {
        AssistantService.start(context)
        // explicit = the user tapped the mic — always open the ear, even with Hands-free off
        AgentEngine.startSession(context, explicit = true)
        refreshPermissions()
        // Mic on = fresh session: undo any HIDE dismissal of the floating cursor.
        reconcileFloatingCursor(force = true)
    }

    fun stopListening() {
        AssistantService.stop(context) // onDestroy → engine.detachService() parks the loop
    }

    fun submitText(text: String) = AgentEngine.submitText(text)

    fun stopAll() = AgentEngine.stopAll()

    fun approve() = AgentEngine.approvePending()

    fun deny() = AgentEngine.denyPending()

    fun clearNotice() = AgentEngine.clearNotice()
    fun clearLog() = AgentEngine.clearLog()
    fun copiedToClipboard() = AgentEngine.notifyUser("Copied to clipboard.")

    fun clearHistory() {
        AgentEngine.clearHistory()
        refreshPermissions()
    }

    // ---- Navigation ---------------------------------------------------------------------------

    fun openSettings() {
        _nav.value = Nav.SETTINGS
    }

    fun openAssistant() {
        _nav.value = Nav.ASSISTANT
    }

    fun navigate(target: Nav) {
        _nav.value = target
    }

    // ---- Settings -----------------------------------------------------------------------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        SettingsRepository.get(context).update(transform)
        AgentEngine.onSettingsChanged()
        refreshPermissions()
    }

    fun clearKey() {
        SettingsRepository.get(context).clearKey()
        refreshPermissions()
    }

    fun testConnection(onResult: (String) -> Unit): Job = viewModelScope.launch {
        val s = settings.value
        val result = try {
            val client = LlmClients.forSettings(s)
            val reply = client.test(s)
            "Connected — ${s.model} replied: \"$reply\""
        } catch (t: Throwable) {
            "Failed: ${t.message ?: t.javaClass.simpleName}"
        }
        onResult(result)
    }

    // ---- Screen vision ------------------------------------------------------------------------

    fun startProjection(resultCode: Int, data: Intent) {
        AssistantService.startWithProjection(context, resultCode, data)
    }

    fun stopProjection() {
        AgentEngine.stopProjection()
    }
}
