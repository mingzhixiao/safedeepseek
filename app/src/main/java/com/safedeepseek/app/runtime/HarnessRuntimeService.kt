package com.safedeepseek.app.runtime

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class EnginePhase {
    NOT_INSTALLED,
    INSTALLING,
    STOPPED,
    RUNNING,
    ERROR
}

data class RuntimeStatus(
    val phase: EnginePhase = EnginePhase.NOT_INSTALLED,
    val prootAvailable: Boolean = false,
    val message: String = "Linux environment not initialized",
    val logs: List<String> = emptyList()
)

class HarnessRuntimeService : Service() {

    companion object {
        private const val CHANNEL_ID = "safedeepseek_harness_runtime"
        private const val NOTIFICATION_ID = 1002
        private const val ACTION_INSTALL = "com.safedeepseek.app.runtime.INSTALL"
        private const val ACTION_START = "com.safedeepseek.app.runtime.START"
        private const val ACTION_STOP = "com.safedeepseek.app.runtime.STOP"

        private val _status = MutableStateFlow(RuntimeStatus())
        val status: StateFlow<RuntimeStatus> = _status.asStateFlow()

        fun refreshInitialState(context: Context) {
            val prootOk = ProotPaths.prootBinary(context) != null
            val installed = ProotPaths.isRootfsInstalled(context)
            _status.value = _status.value.copy(
                prootAvailable = prootOk,
                phase = when {
                    _status.value.phase == EnginePhase.RUNNING -> EnginePhase.RUNNING
                    installed -> EnginePhase.STOPPED
                    else -> EnginePhase.NOT_INSTALLED
                },
                message = when {
                    !prootOk -> "libproot.so missing (bundle in jniLibs/arm64-v8a)"
                    installed -> "Linux rootfs ready"
                    else -> "Tap Bootstrap Linux to install Alpine + DeepSeek Harness"
                }
            )
        }

        fun installLinux(context: Context) {
            dispatch(context, ACTION_INSTALL)
        }

        fun startHarness(context: Context) {
            dispatch(context, ACTION_START)
        }

        fun stopHarness(context: Context) {
            dispatch(context, ACTION_STOP)
        }

        private fun dispatch(context: Context, action: String) {
            val intent = Intent(context, HarnessRuntimeService::class.java).apply {
                this.action = action
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var harnessProcess: Process? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_INSTALL -> {
                startForeground(NOTIFICATION_ID, buildNotification("Bootstrapping Linux environment..."))
                scope.launch { doInstall() }
            }
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, buildNotification("Running DeepSeek Harness (127.0.0.1:3080)"))
                scope.launch { doStartHarness() }
            }
            ACTION_STOP -> {
                stopProcess()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopProcess()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun doInstall() {
        updateStatus(EnginePhase.INSTALLING, "Installing Alpine Linux rootfs...")
        try {
            LinuxBootstrap.installRootfs(this) { appendLog(it) }
            if (ProotPaths.prootBinary(this) != null) {
                appendLog("Running /root/setup-dsh.sh inside PRoot...")
                val code = LinuxBootstrap.runInProot(this, "/root/setup-dsh.sh") { appendLog(it) }
                appendLog("setup-dsh.sh exited with code $code")
            } else {
                appendLog("WARNING: libproot.so not bundled yet; rootfs extracted, skipping PRoot setup.")
            }
            updateStatus(EnginePhase.STOPPED, "Linux & DeepSeek Harness ready")
        } catch (e: Exception) {
            appendLog("Install error: ${e.message}")
            updateStatus(EnginePhase.ERROR, "Install failed: ${e.message}")
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun doStartHarness() {
        val proot = ProotPaths.prootBinary(this)
        if (proot == null) {
            updateStatus(EnginePhase.ERROR, "libproot.so missing in nativeLibraryDir")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (!ProotPaths.isRootfsInstalled(this)) {
            updateStatus(EnginePhase.NOT_INSTALLED, "Install Linux rootfs first")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        stopProcess()
        updateStatus(EnginePhase.RUNNING, "DeepSeek Harness listening on ${ProotPaths.HARNESS_URL}")

        try {
            val pb = ProotCommandBuilder.build(
                prootPath = proot.absolutePath,
                rootfsPath = ProotPaths.rootfsDir(this).absolutePath,
                tmpDirPath = ProotPaths.tmpDir(this).absolutePath,
                command = listOf(
                    "/bin/sh",
                    "-lc",
                    "dsh web --host 127.0.0.1 --port ${ProotPaths.HARNESS_PORT}"
                )
            )
            val proc = pb.start()
            harnessProcess = proc
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { appendLog("[dsh] $it") }
            }
            val code = proc.waitFor()
            appendLog("DeepSeek Harness exited ($code)")
            updateStatus(EnginePhase.STOPPED, "DeepSeek Harness stopped ($code)")
        } catch (e: Exception) {
            appendLog("Harness error: ${e.message}")
            updateStatus(EnginePhase.ERROR, "Harness error: ${e.message}")
        }
    }

    private fun stopProcess() {
        harnessProcess?.destroyForcibly()
        harnessProcess = null
        val installed = ProotPaths.isRootfsInstalled(this)
        updateStatus(
            if (installed) EnginePhase.STOPPED else EnginePhase.NOT_INSTALLED,
            "DeepSeek Harness stopped"
        )
    }

    private fun updateStatus(phase: EnginePhase, message: String) {
        _status.value = _status.value.copy(
            phase = phase,
            prootAvailable = ProotPaths.prootBinary(this) != null,
            message = message
        )
    }

    private fun appendLog(line: String) {
        val updated = (_status.value.logs + line).takeLast(200)
        _status.value = _status.value.copy(logs = updated)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "DeepSeek Harness Runtime",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("SafeDeepSeek Linux Runtime")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
