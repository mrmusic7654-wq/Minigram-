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
import com.minigram.skydive.service.AssistantService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Nav { ASSISTANT, SETTINGS }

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

    init {
        AgentEngine.ensureInitialized(context)
    }

    val state: StateFlow<AgentEngine.EngineState> = AgentEngine.state
    val settings: StateFlow<AppSettings> = SettingsRepository.get(context).settings

    private val _permissions = MutableStateFlow(PermissionState())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    private val _nav = MutableStateFlow(Nav.ASSISTANT)
    val nav: StateFlow<Nav> = _nav.asStateFlow()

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
    }

    // ---- Session ------------------------------------------------------------------------------

    fun toggleListening() {
        if (state.value.listening) stopListening() else startListening()
    }

    fun startListening() {
        AssistantService.start(context)
        AgentEngine.startSession(context)
        refreshPermissions()
    }

    fun stopListening() {
        AssistantService.stop(context) // onDestroy → engine.detachService() parks the loop
    }

    fun submitText(text: String) = AgentEngine.submitText(text)

    fun stopAll() = AgentEngine.stopAll()

    fun approve() = AgentEngine.approvePending()

    fun deny() = AgentEngine.denyPending()

    fun clearNotice() = AgentEngine.clearNotice()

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
