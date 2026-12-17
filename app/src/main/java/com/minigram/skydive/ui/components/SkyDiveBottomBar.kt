package com.minigram.skydive.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.minigram.skydive.ui.Nav

private fun iconFor(nav: Nav) = when (nav) {
    Nav.ASSISTANT -> Icons.Filled.Mic
    Nav.LOG -> Icons.Filled.History
    Nav.THEMES -> Icons.Filled.Palette
    Nav.SETTINGS -> Icons.Filled.Settings
}

/** Neon bottom navigation shared by every screen: Talk · Log · Themes · Settings. */
@Composable
fun SkyDiveBottomBar(current: Nav, onNav: (Nav) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        Nav.entries.forEach { item ->
            NavigationBarItem(
                selected = current == item,
                onClick = { onNav(item) },
                icon = { Icon(iconFor(item), contentDescription = item.label) },
                label = { Text(item.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}
