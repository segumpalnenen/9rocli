package app.ninerocli

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

object AppState {
    var installing by mutableStateOf(false)
    var installStage by mutableStateOf("")
    var installProgress by mutableStateOf("")
    var installError by mutableStateOf("")
    var installedStages by mutableStateOf<List<String>>(emptyList())
    var runtimeReady by mutableStateOf(false)
    var routerRunning by mutableStateOf(false)
    var routerHealthy by mutableStateOf(false)
    var routerStatus by mutableStateOf("Berhenti")
    var routerAutoStartDone = false
    var logVersion by mutableStateOf(0)
}

object LogStore {
    private val lock = Any()
    private var logFile: File? = null
    private val lines = ArrayDeque<String>()

    fun init(file: File) {
        synchronized(lock) {
            logFile = file
            file.parentFile?.mkdirs()
            if (file.exists()) {
                file.readLines().takeLast(400).forEach { lines.addLast(it) }
            }
        }
    }

    fun append(text: String) {
        val clean = ProotCommand.stripAnsi(text).trimEnd()
        if (clean.isEmpty()) return
        synchronized(lock) {
            clean.lines().forEach { line ->
                if (lines.lastOrNull() == line) return@forEach
                lines.addLast(line)
                while (lines.size > 600) lines.removeFirst()
                try {
                    logFile?.appendText(line + "\n")
                } catch (_: Exception) {
                }
            }
        }
        AppState.logVersion++
    }

    fun text(): String {
        synchronized(lock) {
            return lines.joinToString("\n")
        }
    }

    fun lastLines(count: Int): String {
        synchronized(lock) {
            return lines.takeLast(count).joinToString("\n")
        }
    }
}
