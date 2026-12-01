package com.safedeepseek.app.gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.safedeepseek.app.MainActivity
import com.safedeepseek.app.runtime.ProotPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class Gateway2faService : Service() {

    companion object {
        private const val CHANNEL_ID = "safedeepseek_2fa_gateway"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "com.safedeepseek.app.gateway.START"
        private const val ACTION_STOP = "com.safedeepseek.app.gateway.STOP"

        private val _status = MutableStateFlow(GatewayStatus())
        val status: StateFlow<GatewayStatus> = _status.asStateFlow()

        fun startGateway(context: Context) {
            val intent = Intent(context, Gateway2faService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopGateway(context: Context) {
            val intent = Intent(context, Gateway2faService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private lateinit var engine: GatewayEngine
    private lateinit var workspaceDir: File

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        workspaceDir = ProotPaths.workspaceDir(this)

        engine = GatewayEngine(
            onStatusChanged = { newStatus ->
                _status.value = newStatus
                if (newStatus.isRunning) {
                    updateNotification(newStatus)
                }
            },
            onExpiredOrStopped = { _ ->
                EnvHarnessManager.wipeEnvHarness(workspaceDir)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                engine.stop("Panic Kill / Stopped by user")
                EnvHarnessManager.wipeEnvHarness(workspaceDir)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val targets = SecureTargetStore(this).loadTargets()
                startForeground(NOTIFICATION_ID, buildNotification("Starting 2FA Gateway..."))
                val st = engine.start(targets)
                EnvHarnessManager.writeEnvHarness(workspaceDir, st.token)
                EnvHarnessManager.writeSandboxPrompt(workspaceDir)
                _status.value = st.copy(envInjected = true)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (::engine.isInitialized && engine.isRunning()) {
            engine.stop("Service destroyed")
            EnvHarnessManager.wipeEnvHarness(workspaceDir)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "2FA Mediation Gateway",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Runs the local 127.0.0.1 2-hour 2FA mediation gateway"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(status: GatewayStatus) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val mins = status.remainingSeconds / 60
        val secs = status.remainingSeconds % 60
        val text = "Token: ${status.token} | Expires in ${mins}m ${secs}s | Active: ${status.activeConnections}"
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val killIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, Gateway2faService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("SafeDeepSeek 2FA Gateway")
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Panic Kill", killIntent)
            .setOngoing(true)
            .build()
    }
}
