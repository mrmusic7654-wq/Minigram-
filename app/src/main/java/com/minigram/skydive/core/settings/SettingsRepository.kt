package com.minigram.skydive.core.settings

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Model provider for BYOK. CUSTOM = any OpenAI-compatible endpoint (OpenRouter-style gateways, Ollama, LM Studio, Groq, vLLM, …). */
enum class Provider(val label: String, val defaultBaseUrl: String, val defaultModel: String) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    ANTHROPIC("Anthropic", "https://api.anthropic.com", "claude-3-5-haiku-latest"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.0-flash"),
    GROQ("Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b"),
    XAI("xAI Grok", "https://api.x.ai/v1", "grok-4.3"),
    CUSTOM("OpenAI-compatible / local", "http://10.0.2.2:11434/v1", "llama3.2");
}

/** How much of the screen the model gets every turn. */
enum class ScreenContextMode(val label: String) {
    OFF("Off (text only)"),
    TREE("Accessibility tree"),
    SCREENSHOT("Screenshot"),
    BOTH("Screenshot + tree");
}

/** When to pause for on-screen approval (Skydive pauses before send/delete). */
enum class ApprovalMode(val label: String) {
    ALWAYS("Always ask"),
    RISKY("Risky actions only"),
    NEVER("Never ask");
}

/** Skydive's Action speed: Deliberate / Balanced / Fast → delay between executed actions. */
enum class ActionSpeed(val label: String, val delayMs: Long) {
    DELIBERATE("Deliberate", 900),
    BALANCED("Balanced", 450),
    FAST("Fast", 120);
}

/** Who speaks the replies: the on-device engine or Groq's cloud TTS (Orpheus/PlayAI). */
enum class VoiceEngine(val label: String) {
    ANDROID("Android (on-device)"),
    GROQ("Groq (cloud voices)");
}

/** Who hears the user: the phone's speech service or Groq's cloud Whisper. */
enum class SttEngine(val label: String) {
    ANDROID("On-device (Google)"),
    GROQ("Groq Whisper (cloud)");
}

/** Groq Orpheus English voices (canopylabs/orpheus-v1-english). */
val GROQ_TTS_VOICES = listOf("hannah", "troy", "austin", "daniel", "autumn", "diana")

/** Visual theme of the whole app (screens, buttons, orb). */
enum class AppTheme(val label: String) {
    CYBERPUNK("Cyberpunk Neon"),
    DEEP_SEA("Deep Sea"),
    SYNTHWAVE("Synthwave"),
    TERMINAL("Terminal"),
}

data class AppSettings(
    val provider: Provider = Provider.OPENAI,
    val apiKey: String = "",
    val baseUrl: String = Provider.OPENAI.defaultBaseUrl,
    val model: String = Provider.OPENAI.defaultModel,
    val language: String = "",
    val customInstructions: String = "",
    val screenContext: ScreenContextMode = ScreenContextMode.TREE,
    val approval: ApprovalMode = ApprovalMode.NEVER,
    val actionSpeed: ActionSpeed = ActionSpeed.BALANCED,
    val handsFree: Boolean = true,
    val earlyStart: Boolean = true,
    val speakReplies: Boolean = true,
    val speechRate: Float = 1.0f,
    val guidePointer: Boolean = true,
    val maxHistoryMessages: Int = 24,
    val voiceEngine: VoiceEngine = VoiceEngine.ANDROID,
    val groqVoice: String = "hannah",
    val groqApiKey: String = "",
    val appTheme: AppTheme = AppTheme.CYBERPUNK,
    val floatingCursor: Boolean = false,
    val sttEngine: SttEngine = SttEngine.GROQ,
    val bootStart: Boolean = true,
    val taskBox: Boolean = true,
) {
    /** Local endpoints (Ollama etc.) legitimately run with no key. */
    val keyConfigured: Boolean get() = apiKey.isNotBlank() || provider == Provider.CUSTOM

    /**
     * Key used for Groq cloud voices: a dedicated Groq key when chat runs on another
     * provider, otherwise the main key (provider == GROQ).
     */
    val effectiveGroqKey: String
        get() = groqApiKey.ifBlank { if (provider == Provider.GROQ) apiKey else "" }
}

/**
 * Single source of truth for settings. Stored in EncryptedSharedPreferences backed by the
 * Android Keystore (AES-256-GCM); falls back to plain prefs only if the Keystore path is
 * broken on a particular device (logged once, no key material ever logged).
 */
class SettingsRepository private constructor(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "skydive_settings",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (t: Throwable) {
        Log.w(TAG, "EncryptedSharedPreferences unavailable, falling back to plain prefs")
        context.getSharedPreferences("skydive_settings_plain", Context.MODE_PRIVATE)
    }

    // One-time migration: previous versions enabled approval on every action. Turn it
    // off for existing installs too; an explicit choice made afterwards is preserved.
    init {
        if (!prefs.getBoolean(KEY_APPROVAL_RESET_V1, false)) {
            prefs.edit().putString(KEY_APPROVAL, ApprovalMode.NEVER.name)
                .putBoolean(KEY_APPROVAL_RESET_V1, true).apply()
        }
    }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun current(): AppSettings = _settings.value

    private fun slot(provider: Provider): String = "key_" + provider.name.lowercase()

    private fun load(): AppSettings {
        val s = AppSettings()
        val provider = runCatching { Provider.valueOf(prefs.getString(KEY_PROVIDER, s.provider.name)!!) }.getOrDefault(s.provider)
        // Per-provider key slots: switching providers restores that provider's own key.
        // KEY_API_KEY is the legacy single-key field, migrated into the active slot.
        val providerKey = prefs.getString(slot(provider), null)
            ?: prefs.getString(KEY_API_KEY, "") ?: ""
        return AppSettings(
            provider = provider,
            apiKey = providerKey,
            baseUrl = prefs.getString(KEY_BASE_URL, provider.defaultBaseUrl) ?: provider.defaultBaseUrl,
            model = prefs.getString(KEY_MODEL, provider.defaultModel) ?: provider.defaultModel,
            language = prefs.getString(KEY_LANGUAGE, s.language) ?: s.language,
            customInstructions = prefs.getString(KEY_INSTRUCTIONS, "") ?: "",
            screenContext = runCatching { ScreenContextMode.valueOf(prefs.getString(KEY_SCREEN, s.screenContext.name)!!) }.getOrDefault(s.screenContext),
            approval = runCatching { ApprovalMode.valueOf(prefs.getString(KEY_APPROVAL, s.approval.name)!!) }.getOrDefault(s.approval),
            actionSpeed = runCatching { ActionSpeed.valueOf(prefs.getString(KEY_SPEED, s.actionSpeed.name)!!) }.getOrDefault(s.actionSpeed),
            handsFree = prefs.getBoolean(KEY_HANDS_FREE, s.handsFree),
            earlyStart = prefs.getBoolean(KEY_EARLY_START, s.earlyStart),
            speakReplies = prefs.getBoolean(KEY_SPEAK, s.speakReplies),
            speechRate = prefs.getFloat(KEY_RATE, s.speechRate),
            guidePointer = prefs.getBoolean(KEY_POINTER, s.guidePointer),
            maxHistoryMessages = prefs.getInt(KEY_HISTORY, s.maxHistoryMessages),
            voiceEngine = runCatching { VoiceEngine.valueOf(prefs.getString(KEY_VOICE_ENGINE, s.voiceEngine.name)!!) }.getOrDefault(s.voiceEngine),
            groqVoice = prefs.getString(KEY_GROQ_VOICE, s.groqVoice) ?: s.groqVoice,
            groqApiKey = prefs.getString(KEY_GROQ_KEY, "") ?: "",
            appTheme = runCatching { AppTheme.valueOf(prefs.getString(KEY_THEME, s.appTheme.name)!!) }.getOrDefault(s.appTheme),
            floatingCursor = prefs.getBoolean(KEY_FLOAT_CURSOR, s.floatingCursor),
            sttEngine = runCatching { SttEngine.valueOf(prefs.getString(KEY_STT_ENGINE, s.sttEngine.name)!!) }.getOrDefault(s.sttEngine),
            bootStart = prefs.getBoolean(KEY_BOOT_START, s.bootStart),
            taskBox = prefs.getBoolean(KEY_TASK_BOX, s.taskBox),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val current = _settings.value
        var next = transform(current)
        if (next.provider != current.provider) {
            // Park the outgoing provider's key in its own slot…
            if (current.apiKey.isNotBlank()) {
                prefs.edit().putString(slot(current.provider), current.apiKey).apply()
            }
            // …and restore the incoming provider's key unless the caller set a new one.
            if (next.apiKey == current.apiKey) {
                val saved = prefs.getString(slot(next.provider), null)
                next = next.copy(apiKey = ProviderKeySelection.incoming(
                    saved, next.provider == Provider.GROQ, current.groqApiKey
                ))
            }
        }
        _settings.value = next
        prefs.edit()
            .putString(slot(next.provider), next.apiKey)
            .putString(KEY_PROVIDER, next.provider.name)
            .putString(KEY_API_KEY, next.apiKey)
            .putString(KEY_BASE_URL, next.baseUrl)
            .putString(KEY_MODEL, next.model)
            .putString(KEY_LANGUAGE, next.language)
            .putString(KEY_INSTRUCTIONS, next.customInstructions)
            .putString(KEY_SCREEN, next.screenContext.name)
            .putString(KEY_APPROVAL, next.approval.name)
            .putString(KEY_SPEED, next.actionSpeed.name)
            .putBoolean(KEY_HANDS_FREE, next.handsFree)
            .putBoolean(KEY_EARLY_START, next.earlyStart)
            .putBoolean(KEY_SPEAK, next.speakReplies)
            .putFloat(KEY_RATE, next.speechRate)
            .putBoolean(KEY_POINTER, next.guidePointer)
            .putInt(KEY_HISTORY, next.maxHistoryMessages)
            .putString(KEY_VOICE_ENGINE, next.voiceEngine.name)
            .putString(KEY_GROQ_VOICE, next.groqVoice)
            .putString(KEY_GROQ_KEY, next.groqApiKey)
            .putString(KEY_THEME, next.appTheme.name)
            .putBoolean(KEY_FLOAT_CURSOR, next.floatingCursor)
            .putString(KEY_STT_ENGINE, next.sttEngine.name)
            .putBoolean(KEY_BOOT_START, next.bootStart)
            .putBoolean(KEY_TASK_BOX, next.taskBox)
            .apply()
    }

    fun clearKey() = update { it.copy(apiKey = "") }

    companion object {
        private const val TAG = "SkyDiveSettings"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_INSTRUCTIONS = "instructions"
        private const val KEY_SCREEN = "screen_context"
        private const val KEY_APPROVAL = "approval"
        private const val KEY_APPROVAL_RESET_V1 = "approval_reset_v1"
        private const val KEY_SPEED = "speed"
        private const val KEY_HANDS_FREE = "hands_free"
        private const val KEY_EARLY_START = "early_start"
        private const val KEY_SPEAK = "speak"
        private const val KEY_RATE = "rate"
        private const val KEY_POINTER = "pointer"
        private const val KEY_HISTORY = "history"
        private const val KEY_VOICE_ENGINE = "voice_engine"
        private const val KEY_GROQ_VOICE = "groq_voice"
        private const val KEY_GROQ_KEY = "groq_key"
        private const val KEY_THEME = "app_theme"
        private const val KEY_FLOAT_CURSOR = "floating_cursor"
        private const val KEY_STT_ENGINE = "stt_engine"
        private const val KEY_BOOT_START = "boot_start"
        private const val KEY_TASK_BOX = "task_box"

        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
    }
}
