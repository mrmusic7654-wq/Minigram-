package com.minigram.skydive

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.minigram.skydive.ui.AssistantScreen
import com.minigram.skydive.ui.AssistantViewModel
import com.minigram.skydive.ui.LogScreen
import com.minigram.skydive.ui.ThemesScreen
import com.minigram.skydive.ui.Nav
import com.minigram.skydive.ui.SettingsScreen
import com.minigram.skydive.ui.theme.SkyDiveTheme

/**
 * Single-activity host: four Compose screens (Talk / Log / Themes / Settings) and every runtime
 * permission flow Skydive needs on a phone — microphone, notifications, MediaProjection
 * screen consent, overlay, and a jump to the system Accessibility settings page.
 */
class MainActivity : ComponentActivity() {

    private val vm: AssistantViewModel by viewModels()

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) vm.startListening() else vm.refreshPermissions()
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            vm.refreshPermissions()
        }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                vm.startProjection(result.resultCode, data)
            }
            vm.refreshPermissions()
        }

    private val overlayLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            vm.refreshPermissions()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.refreshPermissions()

        setContent {
            val settings by vm.settings.collectAsState()
            SkyDiveTheme(theme = settings.appTheme) {
                val state by vm.state.collectAsState()
                val permissions by vm.permissions.collectAsState()
                val nav by vm.nav.collectAsState()

                when (nav) {
                    Nav.ASSISTANT -> AssistantScreen(
                        state = state,
                        permissions = permissions,
                        screenContext = settings.screenContext,
                        onMicToggle = {
                            if (!permissions.mic) {
                                micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                vm.toggleListening()
                            }
                        },
                        onSubmit = vm::submitText,
                        onStop = vm::stopAll,
                        onApprove = vm::approve,
                        onDeny = vm::deny,
                        onOpenSettings = vm::openSettings,
                        onRequestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                        onOpenAccessibility = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onRequestScreen = { requestScreenCapture() },
                        onOpenOverlay = {
                            overlayLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onClearNotice = vm::clearNotice,
                        onCopied = vm::copiedToClipboard,
                        nav = nav,
                        onNav = vm::navigate,
                    )

                    Nav.SETTINGS -> SettingsScreen(
                        settings = settings,
                        permissions = permissions,
                        screenActive = state.screenActive,
                        onBack = vm::openAssistant,
                        onUpdate = vm::updateSettings,
                        onTest = { cb -> vm.testConnection(cb) },
                        onClearHistory = vm::clearHistory,
                        onClearKey = vm::clearKey,
                        onRequestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                        onRequestNotifications = {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onOpenAccessibility = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onRequestScreen = { requestScreenCapture() },
                        onOpenOverlay = {
                            overlayLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onOpenBattery = {
                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        },
                        nav = nav,
                        onNav = vm::navigate,
                    )

                    Nav.LOG -> LogScreen(
                        log = state.log,
                        onClear = vm::clearLog,
                        nav = nav,
                        onNav = vm::navigate,
                    )

                    Nav.THEMES -> ThemesScreen(
                        current = settings.appTheme,
                        onPick = { theme -> vm.updateSettings { it.copy(appTheme = theme) } },
                        nav = nav,
                        onNav = vm::navigate,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }

    private fun requestScreenCapture() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
