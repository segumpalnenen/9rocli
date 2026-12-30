package app.ninerocli

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class RouterService : Service() {

    @Volatile
    private var process: Process? = null

    @Volatile
    private var stopping = false

    @Volatile
    private var heldStdin: java.io.OutputStream? = null

    @Volatile
    private var lastRouterLine = ""


    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRouter()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("9Router berjalan di 127.0.0.1:20128"))
        if (process == null) {
            stopping = false
            AppState.routerRunning = true
            AppState.routerStatus = "Menyalakan..."
            thread(name = "9router") { runRouter() }
            thread(name = "9router-health") { healthLoop() }
        }
        return START_STICKY
    }

    private fun runRouter() {
        val manager = RuntimeManager(applicationContext)
        var exitCode: Int? = null
        try {
            val started = manager.startGuestProcess(
                "exec 9router --port 20128 --host 127.0.0.1 --no-browser --log --skip-update",
                mapOf("PORT" to "20128", "HOSTNAME" to "127.0.0.1"),
                keepStdinOpen = true
            )
            process = started
            heldStdin = started.outputStream
            LogStore.append("9Router dimulai (127.0.0.1:20128, tanpa menu interaktif).")
            started.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    val clean = ProotCommand.stripAnsi(raw).trim()
                    if (clean.isNotEmpty()) {
                        lastRouterLine = clean
                        AppState.routerLastLine = clean
                    }
                    LogStore.append("[9router] " + ProotCommand.stripAnsi(raw))
                }
            }
            exitCode = started.waitFor()
            LogStore.append("9Router berhenti, kode keluar $exitCode")
        } catch (error: Exception) {
            LogStore.append("9Router gagal jalan: ${error.message}")
            lastRouterLine = error.message ?: "gagal jalan"
            AppState.routerLastLine = lastRouterLine
        } finally {
            try {
                heldStdin?.close()
            } catch (_: Exception) {
            }
            heldStdin = null
            process = null
            AppState.routerRunning = false
            AppState.routerHealthy = false
            AppState.routerStatus = when {
                stopping -> "Berhenti"
                exitCode != null -> "Berhenti (kode keluar $exitCode)"
                else -> "Berhenti (gagal jalan)"
            }
            stopForeground(true)
            stopSelf()
        }
    }

    private fun healthLoop() {
        while (!stopping && AppState.routerRunning && process != null) {
            val healthy = checkHealth()
            if (stopping || process == null) return
            AppState.routerHealthy = healthy
            AppState.routerStatus = if (healthy) "Berjalan, dashboard siap" else "Menyalakan, menunggu dashboard"
            try {
                Thread.sleep(3000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun checkHealth(): Boolean {
        return try {
            val connection = URL("http://127.0.0.1:20128/").openConnection() as HttpURLConnection
            connection.connectTimeout = 2000
            connection.readTimeout = 2000
            connection.instanceFollowRedirects = false
            val code = connection.responseCode
            connection.disconnect()
            code in 200..499
        } catch (_: Exception) {
            false
        }
    }

    private fun stopRouter() {
        stopping = true
        AppState.routerAutoStartDone = true
        AppState.routerStatus = "Menghentikan..."
        thread(name = "9router-stop") {
            try {
                process?.destroy()
                Thread.sleep(1500)
                process?.destroyForcibly()
            } catch (_: Exception) {
            }
            RuntimeManager(applicationContext).killGuestByPattern("9router")
            AppState.routerRunning = false
            AppState.routerHealthy = false
            AppState.routerStatus = "Berhenti"
            stopForeground(true)
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopping = true
        try {
            process?.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun buildNotification(text: String): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "9Router",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("9Rocli")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.ninerocli.STOP_ROUTER"
        private const val CHANNEL_ID = "9router"
        private const val NOTIFICATION_ID = 20128

        fun start(context: Context) {
            AppState.routerAutoStartDone = true
            val intent = Intent(context, RouterService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, RouterService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
