package com.minigram.skydive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minigram.skydive.core.agent.AgentEngine
import com.minigram.skydive.ui.theme.LocalExtra
import com.minigram.skydive.ui.components.SkyDiveBottomBar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun tagFor(kind: AgentEngine.LogKind): Pair<String, androidx.compose.ui.graphics.Color> =
    when (kind) {
        AgentEngine.LogKind.USER -> "[YOU]" to LocalExtra.current.violet
        AgentEngine.LogKind.REPLY -> "[AI]" to MaterialTheme.colorScheme.primary
        AgentEngine.LogKind.ACTION -> "[ACT]" to MaterialTheme.colorScheme.secondary
        AgentEngine.LogKind.WARN -> "[!!]" to MaterialTheme.colorScheme.error
        AgentEngine.LogKind.INFO -> "[i]" to MaterialTheme.colorScheme.onSurfaceVariant
    }

/**
 * Terminal-style activity log: everything SkyDive heard, replied and did this session,
 * newest at the bottom in monospace.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    log: List<AgentEngine.LogEntry>,
    onClear: () -> Unit,
    nav: Nav,
    onNav: (Nav) -> Unit,
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val listState = rememberLazyListState()

    LaunchedEffect(log.size) {
        if (log.isNotEmpty()) listState.animateScrollToItem(log.size - 1)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Activity Log", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
                actions = {
                    if (log.isNotEmpty()) {
                        IconButton(onClick = onClear) {
                            Icon(Icons.Filled.Delete, contentDescription = "Clear log")
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = { SkyDiveBottomBar(nav, onNav) },
    ) { padding ->
        if (log.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Nothing yet — talk to SkyDive and every\nheard / reply / action shows up here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(log, key = { it.id }) { entry ->
                    val (tag, color) = tagFor(entry.kind)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            timeFormat.format(Date(entry.ts)),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.width(62.dp),
                        )
                        Text(
                            tag,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = color,
                            modifier = Modifier.width(50.dp),
                        )
                        Text(
                            entry.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
