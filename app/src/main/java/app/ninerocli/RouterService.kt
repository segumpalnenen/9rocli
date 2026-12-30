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

    @Volatile
    private var restartRequested = false

    @Volatile
    private var gaveUp = false

    @Volatile
    private var watchdogRestarts = 0


    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRouter()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("9Router berjalan di 127.0.0.1:20128"))
        if (process == null) {
            stopping = false
            restartRequested = false
            gaveUp = false
            watchdogRestarts = 0
            AppState.routerRunning = true
            AppState.routerHealthy = false
            AppState.routerLastLine = ""
            AppState.routerStatus = "Menyalakan..."
            thread(name = "9router") { runRouter() }
            thread(name = "9router-health") { healthLoop() }
        }
        return START_STICKY
    }

    private fun runRouter() {
        val manager = RuntimeManager(applicationContext)
        var exitCode: Int? = null
        while (!stopping) {
            exitCode = null
            try {
                val started = manager.startGuestProcess(
                    "exec 9router --port 20128 --host 127.0.0.1 --no-browser --log --skip-update",
                    mapOf(
                        "PORT" to "20128",
                        "HOSTNAME" to "127.0.0.1",
                        "NODE_OPTIONS" to "--max-old-space-size=768"
                    ),
                    keepStdinOpen = true
                )
                process = started
                heldStdin = started.outputStream
                LogStore.append("9Router dimulai (127.0.0.1:20128, tanpa menu interaktif).")
                started.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val clean = ProotCommand.stripAnsi(raw).trim()
                        if (clean.isNotEmpty() && ProotCommand.isRelevantRouterLine(clean)) {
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
            }
            if (restartRequested && !stopping) {
                restartRequested = false
                AppState.routerHealthy = false
                AppState.routerStatus = "Tidak merespons, menyalakan ulang ($watchdogRestarts dari 2)"
                LogStore.append("Watchdog menyalakan ulang 9Router, percobaan $watchdogRestarts dari 2.")
                continue
            }
            break
        }
        AppState.routerRunning = false
        AppState.routerHealthy = false
        AppState.routerStatus = when {
            gaveUp -> "Tidak merespons"
            stopping -> "Berhenti"
            exitCode != null -> "Berhenti (kode keluar $exitCode)"
            else -> "Berhenti (gagal jalan)"
        }
        stopForeground(true)
        stopSelf()
    }

    private fun healthLoop() {
        var wasHealthy: Boolean? = null
        var failingSince = 0L
        var lastLogAt = 0L
        while (!stopping && AppState.routerRunning) {
            val result = checkHealth()
            if (stopping) return
            val now = System.currentTimeMillis()
            if (result.healthy) {
                failingSince = 0L
                watchdogRestarts = 0
            } else if (failingSince == 0L) {
                failingSince = now
            }
            if (wasHealthy != result.healthy || (!result.healthy && now - lastLogAt >= 15000)) {
                LogStore.append("[health] ${result.detail}")
                lastLogAt = now
            }
            wasHealthy = result.healthy
            AppState.routerHealthy = result.healthy
            if (result.healthy) {
                AppState.routerStatus = "Berjalan, dashboard siap"
            } else if (process != null && failingSince != 0L && now - failingSince >= 60000) {
                if (watchdogRestarts < 2) {
                    watchdogRestarts++
                    failingSince = now
                    AppState.routerStatus =
                        "Tidak merespons, menyalakan ulang ($watchdogRestarts dari 2)"
                    LogStore.append(
                        "Watchdog: 9Router hidup tapi health gagal 60 detik, " +
                            "menyalakan ulang percobaan $watchdogRestarts dari 2."
                    )
                    restartRequested = true
                    thread(name = "9router-watchdog") {
                        try {
                            process?.destroy()
                            Thread.sleep(1500)
                            process?.destroyForcibly()
                        } catch (_: Exception) {
                        }
                        RuntimeManager(applicationContext).killGuestByPattern("9router")
                    }
                } else {
                    gaveUp = true
                    AppState.routerAutoStartDone = true
                    AppState.routerStatus = "Tidak merespons"
                    LogStore.append(
                        "Watchdog: 9Router tetap tidak merespons setelah 2 kali menyalakan ulang, " +
                            "berhenti. Tekan Mulai 9Router di Beranda untuk mencoba lagi."
                    )
                    thread(name = "9router-watchdog-stop") {
                        try {
                            process?.destroy()
                            Thread.sleep(1500)
                            process?.destroyForcibly()
                        } catch (_: Exception) {
                        }
                        RuntimeManager(applicationContext).killGuestByPattern("9router")
                    }
                    return
                }
            } else if (!restartRequested) {
                AppState.routerStatus = "Menyalakan, menunggu dashboard"
            }
            try {
                Thread.sleep(3000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private data class HealthResult(val healthy: Boolean, val detail: String)

    private fun probeHealth(path: String): HealthResult {
        val startedAt = System.currentTimeMillis()
        return try {
            val connection =
                URL("http://127.0.0.1:20128$path").openConnection() as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            val code = connection.responseCode
            connection.disconnect()
            val elapsed = System.currentTimeMillis() - startedAt
            HealthResult(
                code in 200..499,
                "GET $path -> HTTP $code dalam $elapsed ms"
            )
        } catch (error: Exception) {
            val elapsed = System.currentTimeMillis() - startedAt
            HealthResult(
                false,
                "GET $path -> ${error.javaClass.simpleName}: ${error.message} setelah $elapsed ms"
            )
        }
    }

    private fun checkHealth(): HealthResult {
        val api = probeHealth("/api/health")
        if (api.healthy) return api
        val root = probeHealth("/")
        return if (root.healthy) {
            HealthResult(true, "${api.detail}; cadangan ${root.detail}")
        } else {
            HealthResult(false, "${api.detail}; cadangan ${root.detail}")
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
