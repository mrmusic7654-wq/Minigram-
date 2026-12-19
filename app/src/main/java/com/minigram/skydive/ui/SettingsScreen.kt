package com.minigram.skydive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import com.minigram.skydive.core.settings.AppTheme
import com.minigram.skydive.core.settings.ActionSpeed
import com.minigram.skydive.core.settings.AppSettings
import com.minigram.skydive.core.settings.ApprovalMode
import com.minigram.skydive.core.settings.GROQ_TTS_VOICES
import com.minigram.skydive.core.settings.Provider
import com.minigram.skydive.core.settings.ScreenContextMode
import com.minigram.skydive.ui.theme.LocalExtra
import com.minigram.skydive.core.settings.SttEngine
import com.minigram.skydive.core.settings.VoiceEngine

private val LANGUAGE_OPTIONS = listOf(
    "" to "System default",
    "en-US" to "English (US)",
    "en-GB" to "English (UK)",
    "hi-IN" to "हिन्दी (Hindi)",
    "ne-NP" to "नेपाली (Nepali)",
    "bn-BD" to "বাংলা",
    "ur-PK" to "اردو",
    "ar-SA" to "العربية",
    "es-ES" to "Español",
    "fr-FR" to "Français",
    "de-DE" to "Deutsch",
    "pt-BR" to "Português (BR)",
    "ru-RU" to "Русский",
    "tr-TR" to "Türkçe",
    "it-IT" to "Italiano",
    "nl-NL" to "Nederlands",
    "id-ID" to "Bahasa Indonesia",
    "ja-JP" to "日本語",
    "ko-KR" to "한국어",
    "zh-CN" to "中文 (简体)",
)

/**
 * Settings — BYOK connection, voice behavior, agent behavior, permissions, data.
 * Everything stays on the phone: keys live in Android Keystore-encrypted prefs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    permissions: PermissionState,
    screenActive: Boolean,
    onBack: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onTest: (((String) -> Unit) -> Unit),
    onClearHistory: () -> Unit,
    onClearKey: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreen: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    nav: Nav,
    onNav: (Nav) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { com.minigram.skydive.ui.components.SkyDiveBottomBar(nav, onNav) },
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ConnectionCard(settings, onUpdate, onTest) }
            item { VoiceCard(settings, onUpdate) }
            item { AgentCard(settings, onUpdate) }
            item { AppearanceCard(settings, onUpdate) }
            item {
                PermissionsCard(
                    permissions = permissions,
                    settings = settings,
                    screenActive = screenActive,
                    onRequestMic = onRequestMic,
                    onRequestNotifications = onRequestNotifications,
                    onOpenAccessibility = onOpenAccessibility,
                    onRequestScreen = onRequestScreen,
                    onOpenOverlay = onOpenOverlay,
                    onOpenBattery = onOpenBattery,
                    onUpdate = onUpdate,
                )
            }
            item { DataCard(onClearHistory, onClearKey) }
            item {
                Text(
                    "SkyDive 1.0 · personal build · no telemetry, no backend.\n" +
                        "Requests go straight from this phone to the provider you chose. " +
                        "Keys use Android Keystore encryption when available; otherwise they are stored in private app preferences.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ConnectionCard(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onTest: (((String) -> Unit) -> Unit),
) {
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }

    SectionCard("Connection (BYOK)") {
        DropdownSetting(
            label = "Provider",
            options = Provider.entries.map { it.label to it },
            selected = settings.provider,
            onSelect = { p ->
                onUpdate { it.copy(provider = p, baseUrl = p.defaultBaseUrl, model = p.defaultModel) }
            },
        )
        OutlinedTextField(
            value = settings.apiKey,
            onValueChange = { v -> onUpdate { it.copy(apiKey = v.trim()) } },
            label = { Text("${settings.provider.label} API key") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showKey) "Hide key" else "Show key",
                    )
                }
            },
            supportingText = {
                Text(
                    when {
                        settings.provider == Provider.CUSTOM ->
                            "Local servers (Ollama, LM Studio) may run with no key."
                        settings.provider == Provider.GEMINI ->
                            "Google AI Studio key — each provider's key is remembered separately."
                        else ->
                            "Each provider has its own key slot. Keystore encryption is used when available."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = settings.baseUrl,
            onValueChange = { v -> onUpdate { it.copy(baseUrl = v) } },
            label = { Text("Base URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "HTTPS is required except for keyless custom HTTP servers. HTTP exposes prompts and screen data to the network.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = settings.model,
            onValueChange = { v -> onUpdate { it.copy(model = v) } },
            label = { Text("Model") },
            singleLine = true,
            supportingText = {
                Text(
                    when (settings.provider) {
                        Provider.OPENAI -> "e.g. gpt-4o-mini, gpt-4o (vision recommended)"
                        Provider.OPENROUTER -> "e.g. openai/gpt-4o-mini, google/gemini-2.0-flash-001"
                        Provider.ANTHROPIC -> "e.g. claude-3-5-haiku-latest"
                        Provider.GEMINI -> "e.g. gemini-2.0-flash"
                        Provider.GROQ ->
                            "openai/gpt-oss-120b (reasoning) · openai/gpt-oss-20b (fastest) · " +
                                "qwen/qwen3.8-27b (only Groq model that reads screenshots)"
                        Provider.XAI -> "e.g. grok-4.7 (flagship) · grok-4.3 (cheap, 1M context)"
                        Provider.CUSTOM -> "whatever your server exposes"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    testing = true
                    testResult = null
                    onTest { result ->
                        testing = false
                        testResult = result
                    }
                },
                enabled = !testing && (settings.keyConfigured || settings.provider == Provider.CUSTOM),
            ) {
                if (testing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Test connection")
            }
            Spacer(Modifier.width(12.dp))
            testResult?.let {
                val ok = it.startsWith("Connected")
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) LocalExtra.current.green else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun VoiceCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    var showGroqKey by remember { mutableStateOf(false) }
    SectionCard("Voice") {
        DropdownSetting(
            label = "Voice engine",
            options = VoiceEngine.entries.map { it.label to it },
            selected = settings.voiceEngine,
            onSelect = { engine -> onUpdate { it.copy(voiceEngine = engine) } },
        )
        if (settings.voiceEngine == VoiceEngine.GROQ || settings.sttEngine == SttEngine.GROQ) {
            DropdownSetting(
                label = "Groq voice",
                options = GROQ_TTS_VOICES.map { it to it },
                selected = settings.groqVoice,
                onSelect = { v -> onUpdate { it.copy(groqVoice = v) } },
            )
            if (settings.provider != Provider.GROQ) {
                OutlinedTextField(
                    value = settings.groqApiKey,
                    onValueChange = { v -> onUpdate { it.copy(groqApiKey = v.trim()) } },
                    label = { Text("Groq API key (voices / Whisper STT)") },
                    singleLine = true,
                    visualTransformation = if (showGroqKey) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showGroqKey = !showGroqKey }) {
                            Icon(
                                if (showGroqKey) Icons.Filled.VisibilityOff
                                else Icons.Filled.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    supportingText = {
                        Text(
                            "Used for cloud voices while chat runs on another provider.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Orpheus voices by Canopy Labs — accept the model terms once at " +
                    "console.groq.com. Arabic replies switch to the Arabic model automatically.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownSetting(
            label = "Speech input (ear)",
            options = SttEngine.entries.map { it.label to it },
            selected = settings.sttEngine,
            onSelect = { e -> onUpdate { it.copy(sttEngine = e) } },
        )
        if (settings.sttEngine == SttEngine.GROQ) {
            Text(
                "Groq Whisper (whisper-large-v3-turbo): clearer transcripts, quiet-speech " +
                    "sensitive, no Google speech service needed — the default whenever a " +
                    "Groq key is present (falls back to on-device otherwise). Barge-in " +
                    "reacts at the end of your sentence.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownSetting(
            label = "Speech language",
            options = LANGUAGE_OPTIONS,
            selected = settings.language,
            onSelect = { tag -> onUpdate { it.copy(language = tag) } },
        )
        SwitchRow(
            label = "Hands-free listening",
            description = "Keep the mic loop running so you can just speak",
            checked = settings.handsFree,
            onChange = { v -> onUpdate { it.copy(handsFree = v) } },
        )
        SwitchRow(
            label = "Early start",
            description = "Begin working before you finish the sentence",
            checked = settings.earlyStart,
            onChange = { v -> onUpdate { it.copy(earlyStart = v) } },
        )
        SwitchRow(
            label = "Speak replies",
            description = "Read answers aloud (interrupt by talking)",
            checked = settings.speakReplies,
            onChange = { v -> onUpdate { it.copy(speakReplies = v) } },
        )
        Column {
            Text(
                "Speech rate — ${"%.1f".format(settings.speechRate)}×",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Slider(
                value = settings.speechRate,
                onValueChange = { v -> onUpdate { it.copy(speechRate = v) } },
                valueRange = 0.5f..2.0f,
            )
        }
    }
}

@Composable
private fun AgentCard(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    var instructions by remember { mutableStateOf(settings.customInstructions) }
    SectionCard("Agent") {
        DropdownSetting(
            label = "Screen context",
            options = ScreenContextMode.entries.map { it.label to it },
            selected = settings.screenContext,
            onSelect = { m -> onUpdate { it.copy(screenContext = m) } },
        )
        DropdownSetting(
            label = "Approval",
            options = ApprovalMode.entries.map { it.label to it },
            selected = settings.approval,
            onSelect = { m -> onUpdate { it.copy(approval = m) } },
        )
        Text(
            "Approval is off by default. Actions may send messages, delete data, or make purchases without asking. You can turn approval back on here.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DropdownSetting(
            label = "Action speed",
            options = ActionSpeed.entries.map { it.label to it },
            selected = settings.actionSpeed,
            onSelect = { s -> onUpdate { it.copy(actionSpeed = s) } },
        )
        SwitchRow(
            label = "Guide pointer overlay",
            description = "Circle where to look instead of acting",
            checked = settings.guidePointer,
            onChange = { v -> onUpdate { it.copy(guidePointer = v) } },
        )
        SwitchRow(
            label = "Start after reboot",
            description = "Resume listening when the phone restarts (permissions already granted)",
            checked = settings.bootStart,
            onChange = { v -> onUpdate { it.copy(bootStart = v) } },
        )
        SwitchRow(
            label = "Result box",
            description = "Floating box showing what SkyDive did after each task (needs overlay permission)",
            checked = settings.taskBox,
            onChange = { v -> onUpdate { it.copy(taskBox = v) } },
        )
        OutlinedTextField(
            value = instructions,
            onValueChange = { v ->
                instructions = v
                onUpdate { it.copy(customInstructions = v) }
            },
            label = { Text("Custom instructions") },
            placeholder = { Text("e.g. Always confirm before opening the camera") },
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PermissionsCard(
    permissions: PermissionState,
    settings: AppSettings,
    screenActive: Boolean,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreen: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    val needsScreen = settings.screenContext == ScreenContextMode.SCREENSHOT ||
        settings.screenContext == ScreenContextMode.BOTH
    SectionCard("Permissions") {
        PermissionRow("Microphone", permissions.mic, "Allow", onRequestMic)
        PermissionRow(
            "Accessibility (see & tap)",
            permissions.accessibility,
            "Enable",
            onOpenAccessibility,
        )
        if (needsScreen) {
            PermissionRow(
                "Screen vision",
                screenActive,
                if (screenActive) "Re-grant" else "Allow",
                onRequestScreen,
            )
        }
        if (settings.guidePointer) {
            PermissionRow("Overlay (pointer)", permissions.overlay, "Grant", onOpenOverlay)
        }
        if (!permissions.notifications) {
            PermissionRow("Notifications", false, "Allow", onRequestNotifications)
        }
        PermissionRow("Battery exemption", true, "Open", onOpenBattery, alwaysShowAction = true)
        FloatingCursorRow(settings, permissions.overlay, onUpdate, onOpenOverlay)
    }
}

/** Toggle for the neon cursor that floats above other apps. */
@Composable
private fun FloatingCursorRow(
    settings: AppSettings,
    overlayGranted: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onOpenOverlay: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            if (settings.floatingCursor && overlayGranted) "✓ " else "○ ",
            color = if (settings.floatingCursor && overlayGranted) LocalExtra.current.green
            else MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Column(Modifier.weight(1f)) {
            Text(
                "Floating cursor",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                if (settings.floatingCursor && overlayGranted) "Drag it anywhere · tap for menu · long-press stops"
                else if (settings.floatingCursor) "Waiting for overlay permission…"
                else "Neon cursor over other apps — Talk / Stop / Hide",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = settings.floatingCursor,
            onCheckedChange = { enabled ->
                if (enabled && !overlayGranted) onOpenOverlay()
                onUpdate { it.copy(floatingCursor = enabled) }
            },
        )
    }
}

/** Theme picker — four neon skins applied instantly across the app. */
@Composable
private fun AppearanceCard(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    SectionCard("Appearance") {
        Text("Theme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Neon skins for every screen, button and the orb — or open Themes below for previews.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            AppTheme.entries.forEach { theme ->
                ThemeChip(
                    theme = theme,
                    selected = settings.appTheme == theme,
                    onClick = { onUpdate { it.copy(appTheme = theme) } },
                )
            }
        }
    }
}

@Composable
private fun ThemeChip(theme: AppTheme, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            theme.label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    action: String,
    onAction: () -> Unit,
    alwaysShowAction: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            if (granted) "✓ " else "○ ",
            color = if (granted) LocalExtra.current.green else MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!granted || alwaysShowAction) {
            OutlinedButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            ) {
                Text(action, style = MaterialTheme.typography.labelMedium)
            }
        } else {
            Text("granted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DataCard(onClearHistory: () -> Unit, onClearKey: () -> Unit) {
    SectionCard("Data") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onClearHistory, modifier = Modifier.weight(1f)) {
                Text("Clear conversation")
            }
            OutlinedButton(onClick = onClearKey, modifier = Modifier.weight(1f)) {
                Text("Forget API key", color = MaterialTheme.colorScheme.error)
            }
        }
        Text(
            "History lives in memory for the session only and is sent to your model provider as context.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun <T> DropdownSetting(
    label: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.second == selected }?.first ?: "—"
    // Plain Box + DropdownMenu: only stable M3 APIs (no menuAnchor() churn across versions).
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = currentLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (optionLabel, value) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
