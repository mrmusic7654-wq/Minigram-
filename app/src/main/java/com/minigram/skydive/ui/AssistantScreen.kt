package com.minigram.skydive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.minigram.skydive.core.agent.AgentEngine
import com.minigram.skydive.core.settings.ScreenContextMode
import com.minigram.skydive.ui.theme.LocalExtra
import com.minigram.skydive.ui.components.OrbVisualizer
import kotlinx.coroutines.delay

/**
 * The home screen: orb + live transcript + composer — Skydive's panel, on a phone.
 * Speak (hands-free loop) or type; approve when asked; Stop is always one tap away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    state: AgentEngine.EngineState,
    permissions: PermissionState,
    screenContext: ScreenContextMode,
    onMicToggle: () -> Unit,
    onSubmit: (String) -> Unit,
    onStop: () -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreen: () -> Unit,
    onOpenOverlay: () -> Unit,
    onClearNotice: () -> Unit,
    onCopied: () -> Unit,
    nav: Nav,
    onNav: (Nav) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Keep the newest message in view while the reply streams in.
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    // Transient notices auto-dismiss.
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(4500)
            onClearNotice()
        }
    }

    val busy = state.phase in setOf(
        AgentEngine.Phase.THINKING,
        AgentEngine.Phase.CONFIRMING,
        AgentEngine.Phase.ACTING,
        AgentEngine.Phase.SPEAKING,
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { com.minigram.skydive.ui.components.SkyDiveBottomBar(nav, onNav) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(phaseColor(state.phase))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("SkyDive", fontWeight = FontWeight.SemiBold)
                    }
                },
                actions = {
                    IconButton(onClick = onStop, enabled = busy || state.listening) {
                        Icon(
                            Icons.Filled.StopCircle,
                            contentDescription = "Stop",
                            tint = if (busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!permissions.ready || needsScreenPermission(screenContext, state.screenActive)) {
                SetupBanner(
                    permissions = permissions,
                    screenContext = screenContext,
                    screenActive = state.screenActive,
                    onRequestMic = onRequestMic,
                    onOpenAccessibility = onOpenAccessibility,
                    onRequestScreen = onRequestScreen,
                    onOpenSettings = onOpenSettings,
                )
            }

            state.notice?.let { notice ->
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(
                        notice,
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            if (state.messages.isEmpty()) {
                EmptyHint(Modifier.weight(1f))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        MessageBubble(msg, onCopied)
                    }
                }
            }

            if (state.partial.isNotBlank()) {
                Text(
                    text = state.partial,
                    color = MaterialTheme.colorScheme.primary,
                    fontStyle = FontStyle.Italic,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }

            if (state.reasoning.isNotBlank()) {
                Text(
                    text = state.reasoning,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.95f),
                    fontStyle = FontStyle.Italic,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }

            // Orb row + mic
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                OrbVisualizer(
                    phase = state.phase,
                    amplitude = state.amplitude,
                    modifier = Modifier.size(76.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        phaseLabel(state.phase),
                        style = MaterialTheme.typography.titleSmall,
                        color = phaseColor(state.phase),
                    )
                    Text(
                        phaseSubLabel(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledIconButton(
                    onClick = onMicToggle,
                    modifier = Modifier.size(60.dp),
                    colors = if (state.listening) {
                        IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary)
                    } else {
                        IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    },
                ) {
                    Icon(
                        if (state.listening) Icons.Filled.Mic else Icons.Filled.MicOff,
                        contentDescription = if (state.listening) "Pause listening" else "Start listening",
                        tint = if (state.listening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Composer
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask anything — or just speak…") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 4,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            onSubmit(text)
                            input = ""
                        }
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.size(50.dp),
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }

    state.pending?.let { pending ->
        ApprovalDialog(pending = pending, onApprove = onApprove, onDeny = onDeny)
    }
}

@Composable
private fun EmptyHint(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Talk to your phone.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Tap the mic once for hands-free, or just start speaking.\nTry: “Open Settings and turn on dark mode.”",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SetupBanner(
    permissions: PermissionState,
    screenContext: ScreenContextMode,
    screenActive: Boolean,
    onRequestMic: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestScreen: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Setup", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.titleSmall)
            if (!permissions.key) {
                BannerRow("Add your API key (BYOK)", "Open", onOpenSettings)
            }
            if (!permissions.mic) {
                BannerRow("Microphone — to hear you", "Allow", onRequestMic)
            }
            if (!permissions.accessibility) {
                BannerRow("Accessibility — to see & tap the screen", "Enable", onOpenAccessibility)
            }
            if (needsScreenPermission(screenContext, screenActive = screenActive)) {
                BannerRow("Screen vision — consent each session", "Allow", onRequestScreen)
            }
        }
    }
}

private fun needsScreenPermission(mode: ScreenContextMode, screenActive: Boolean): Boolean =
    (mode == ScreenContextMode.SCREENSHOT || mode == ScreenContextMode.BOTH) && !screenActive

@Composable
private fun BannerRow(label: String, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
            Text(action, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun MessageBubble(msg: AgentEngine.ChatMessage, onCopied: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val isUser = msg.role == AgentEngine.Role.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.fillMaxWidth(0.94f),
        ) {
            Surface(
                color = if (isUser) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (isUser) 18.dp else 4.dp,
                    bottomEnd = if (isUser) 4.dp else 18.dp,
                ),
                modifier = Modifier.pointerInput(msg.id) {
                    detectTapGestures(
                        onLongPress = {
                            clipboard.setText(AnnotatedString(msg.text))
                            onCopied()
                        },
                    )
                },
            ) {
                Text(
                    text = msg.text + if (msg.streaming) " ▍" else "",
                    color = if (isUser) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            if (msg.steps.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    msg.steps.forEach { step -> StepChip(step) }
                }
            }
        }
    }
}

@Composable
private fun StepChip(step: AgentEngine.Step) {
    Surface(
        color = if (step.ok) LocalExtra.current.green.copy(alpha = 0.14f) else MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Icon(
                if (step.ok) Icons.Filled.CheckCircle else Icons.Filled.Close,
                contentDescription = null,
                tint = if (step.ok) LocalExtra.current.green else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                step.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (step.ok) LocalExtra.current.green else MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ApprovalDialog(
    pending: AgentEngine.PendingBatch,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Approve next action", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column {
                Text(pending.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(pending.actions) { action ->
                        Text(
                            if (action.type in setOf("type_text", "set_text"))
                                "•  ${action.type}${action.ref?.let { " @$it" } ?: ""}:\n${action.text.orEmpty()}"
                            else "•  ${action.label()}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Hands-free? Just say \u201cyes\u201d to approve or \u201cno\u201d to cancel the remaining steps. " +
                        "Otherwise it denies automatically after 60 seconds.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = onApprove,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Approve", color = MaterialTheme.colorScheme.onPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDeny) { Text("Deny", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        },
    )
}

internal fun phaseLabel(phase: AgentEngine.Phase): String = when (phase) {
    AgentEngine.Phase.IDLE -> "Ready"
    AgentEngine.Phase.LISTENING -> "Listening…"
    AgentEngine.Phase.THINKING -> "Thinking…"
    AgentEngine.Phase.CONFIRMING -> "Waiting for approval"
    AgentEngine.Phase.ACTING -> "Working…"
    AgentEngine.Phase.SPEAKING -> "Speaking…"
}

private fun phaseSubLabel(state: AgentEngine.EngineState): String = when (state.phase) {
    AgentEngine.Phase.IDLE ->
        if (state.listening) "Say something" else "Tap the mic — or type below"
    AgentEngine.Phase.LISTENING ->
        if (state.partial.isNotBlank()) state.partial else "Go ahead, I'm listening"
    AgentEngine.Phase.THINKING -> "Reading the screen and planning"
    AgentEngine.Phase.CONFIRMING -> "Tap Approve to let it run"
    AgentEngine.Phase.ACTING ->
        if (state.currentAction.isNotBlank()) "Doing: ${state.currentAction}"
        else "Tapping, swiping, typing…"
    AgentEngine.Phase.SPEAKING -> "Talk to interrupt"
}

@Composable
internal fun phaseColor(phase: AgentEngine.Phase): Color = when (phase) {
    AgentEngine.Phase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    AgentEngine.Phase.LISTENING -> MaterialTheme.colorScheme.primary
    AgentEngine.Phase.THINKING -> MaterialTheme.colorScheme.tertiary
    AgentEngine.Phase.CONFIRMING -> MaterialTheme.colorScheme.error
    AgentEngine.Phase.ACTING -> MaterialTheme.colorScheme.tertiary
    AgentEngine.Phase.SPEAKING -> com.minigram.skydive.ui.theme.LocalExtra.current.violet
}
