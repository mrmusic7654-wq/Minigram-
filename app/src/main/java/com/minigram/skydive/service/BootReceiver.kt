package com.minigram.skydive.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.minigram.skydive.core.service.AccessibilityAgent
import com.minigram.skydive.core.settings.SettingsRepository

/**
 * Brings the always-on session back after a reboot when the user allows it
 * (Settings → "Start after reboot") and the permissions are already granted.
 * Without this the phone comes back deaf until the mic is toggled manually.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val settings = SettingsRepository.get(app).current()
        if (!settings.bootStart || !settings.handsFree) return
        val mic = ContextCompat.checkSelfPermission(
            app, android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!mic || !AccessibilityAgent.isEnabled(app)) return
        try {
            AssistantService.start(app)
        } catch (t: Throwable) {
            // FGS start restrictions on some OEMs — nothing else we can do from here.
        }
    }
}
