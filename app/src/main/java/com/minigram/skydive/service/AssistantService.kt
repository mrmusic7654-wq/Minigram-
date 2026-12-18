package com.minigram.skydive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.minigram.skydive.MainActivity
import com.minigram.skydive.R
import com.minigram.skydive.core.agent.AgentEngine
import com.minigram.skydive.core.screen.ScreenCapturer
import com.minigram.skydive.core.service.AccessibilityAgent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Hosts the always-on listening session as a foreground service — the reason the mic loop
 * survives the screen going off and the app being backgrounded (Skydive's background
 * listening, on Android 9+).
 *
 * FGS types: `microphone` from the start; `mediaProjection` is added on Android 14+ right
 * before the projection is acquired (platform requirement) — below 14 the plain call with
 * manifest-declared types is correct.
 */
class AssistantService : android.app.Service() {

    companion object {
        private const val NOTIF_ID = 42
        private const val CHANNEL_ID = "skydive_session"
        const val ACTION_STOP = "com.minigram.skydive.action.STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AssistantService::class.java)
            )
        }

        fun startWithProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, AssistantService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AssistantService::class.java))
        }
    }

    private var capturer: ScreenCapturer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val svcScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: Job? = null
    private var lastStatus = "«init»"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AgentEngine.stopAll()
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIF_ID, notification)
        }

        acquireWakeLock()
        AgentEngine.ensureInitialized(this)
        AgentEngine.startSession(this)
        startStatusUpdates()

        @Suppress("DEPRECATION")
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (code != Int.MIN_VALUE && data != null) {
            startProjection(code, data)
        }
        return START_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        // Android 14+: the mediaProjection-typed FGS must be running BEFORE getMediaProjection.
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        }
        capturer?.stop()
        val c = ScreenCapturer(this)
        c.onRevoked = { AgentEngine.onProjectionRevoked() }
        if (c.start(resultCode, data)) {
            capturer = c
            AgentEngine.attachCapturer(c)
        } else {
            AgentEngine.onProjectionRevoked()
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SkyDive:session").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    /** Mirror the engine phase into the notification: "Listening — just speak", "Thinking…". */
    private fun startStatusUpdates() {
        if (statusJob != null) return
        statusJob = svcScope.launch {
            AgentEngine.state.collect { st ->
                val text = statusFor(st)
                if (text != lastStatus) {
                    lastStatus = text
                    try {
                        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NOTIF_ID, buildNotification(text))
                    } catch (t: Throwable) {
                        /* channel/service racing teardown */
                    }
                }
            }
        }
    }

    private fun statusFor(st: AgentEngine.EngineState): String = when (st.phase) {
        AgentEngine.Phase.LISTENING ->
            if (st.partial.isNotBlank()) "Hearing: ${st.partial.take(48)}"
            else "Listening — just speak"

        AgentEngine.Phase.THINKING -> "Thinking…"
        AgentEngine.Phase.CONFIRMING -> "Waiting for your approval"
        AgentEngine.Phase.ACTING -> "Working on the screen…"
        AgentEngine.Phase.SPEAKING -> "Speaking…"
        AgentEngine.Phase.IDLE -> getString(R.string.notification_text)
    }

    private fun buildNotification(statusText: String = getString(R.string.notification_text)): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(statusText)
            .setColor(getColor(R.color.notification_color))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_stat_mic, getString(R.string.notification_stop), stopIntent)
            .build()
    }

    override fun onDestroy() {
        svcScope.cancel()
        AgentEngine.detachService()
        capturer?.stop()
        capturer = null
        try {
            wakeLock?.release()
        } catch (t: Throwable) {
            /* ignore */
        }
        wakeLock = null
        super.onDestroy()
    }
}
