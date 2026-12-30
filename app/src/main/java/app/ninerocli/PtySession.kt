package app.ninerocli

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.concurrent.thread

fun signalName(signal: Int): String = when (signal) {
    1 -> "SIGHUP"
    2 -> "SIGINT"
    3 -> "SIGQUIT"
    4 -> "SIGILL"
    6 -> "SIGABRT"
    7 -> "SIGBUS"
    8 -> "SIGFPE"
    9 -> "SIGKILL"
    11 -> "SIGSEGV"
    13 -> "SIGPIPE"
    14 -> "SIGALRM"
    15 -> "SIGTERM"
    31 -> "SIGSYS"
    else -> "sinyal $signal"
}

fun describeExitCode(code: Int): String {
    if (code in 129..192) {
        val signal = code - 128
        return "berhenti karena sinyal ${signalName(signal)} ($signal), kode keluar $code"
    }
    return "selesai, kode keluar $code"
}

class PtySession(
    val key: String,
    val title: String,
    val guestCommand: String,
    private val manager: RuntimeManager
) {
    val emulator = TerminalEmulator(80, 24).also { term ->
        term.onResponse = { response -> writeText(response) }
    }
    var version by mutableStateOf(0L)
        private set
    var running by mutableStateOf(false)
        private set
    var exitCode by mutableStateOf<Int?>(null)
        private set
    var startError by mutableStateOf("")
        private set

    private var process: Process? = null
    private val writeLock = Any()
    private var lastCols = 80
    private var lastRows = 24

    fun start() {
        if (process != null) return
        try {
            manager.ensureClaudeSettings()
            val started = manager.startPtyProcess(guestCommand, lastCols, lastRows)
            process = started
            running = true
            thread(name = "pty-output", isDaemon = true) { readLoop(started) }
            thread(name = "pty-error", isDaemon = true) {
                try {
                    started.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { LogStore.append("[pty] $it") }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (error: Exception) {
            startError = error.message ?: "gagal memulai terminal"
            running = false
            exitCode = -1
            emulator.feedText("\r\nGagal memulai terminal: $startError\r\n")
            version = emulator.version
        }
    }

    private fun readLoop(started: Process) {
        val buffer = ByteArray(8192)
        try {
            while (true) {
                val read = started.inputStream.read(buffer)
                if (read < 0) break
                if (read > 0) {
                    emulator.feed(buffer, read)
                    version = emulator.version
                }
            }
        } catch (_: Exception) {
        }
        val code = try {
            started.waitFor()
        } catch (_: Exception) {
            -1
        }
        exitCode = code
        running = false
        emulator.feedText("\r\n[Claude ${describeExitCode(code)}]\r\n")
        LogStore.append("[pty] Claude ${describeExitCode(code)}")
        version = emulator.version
    }

    fun write(bytes: ByteArray) {
        val target = process ?: return
        if (!running) return
        synchronized(writeLock) {
            try {
                target.outputStream.write(bytes)
                target.outputStream.flush()
            } catch (_: Exception) {
            }
        }
    }

    fun writeText(text: String) {
        write(text.toByteArray(Charsets.UTF_8))
    }

    fun resize(cols: Int, rows: Int) {
        if (cols == lastCols && rows == lastRows) return
        lastCols = cols
        lastRows = rows
        emulator.resize(cols, rows)
        version = emulator.version
        writeText("\u001B]9rocli-resize;$rows;$cols\u0007")
    }

    fun terminate() {
        val target = process ?: return
        try {
            target.destroy()
        } catch (_: Exception) {
        }
        thread(name = "pty-terminate", isDaemon = true) {
            try {
                Thread.sleep(1500)
                if (target.isAlive) target.destroyForcibly()
            } catch (_: Exception) {
            }
        }
    }
}

object TerminalSessions {
    var active by mutableStateOf<PtySession?>(null)
        private set

    fun open(
        key: String,
        title: String,
        guestCommand: String,
        manager: RuntimeManager
    ): PtySession {
        val existing = active
        if (existing != null && existing.key == key) {
            existing.start()
            return existing
        }
        if (existing != null && existing.running) {
            existing.terminate()
        }
        val session = PtySession(key, title, guestCommand, manager)
        active = session
        session.start()
        return session
    }

    fun closeActive() {
        active?.terminate()
        active = null
    }
}
