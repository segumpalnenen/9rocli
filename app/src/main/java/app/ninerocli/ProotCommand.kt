package app.ninerocli

object ProotCommand {

    fun build(
        prootPath: String,
        rootfsPath: String,
        workspacePath: String,
        guestCommand: String,
        extraEnv: Map<String, String> = emptyMap()
    ): List<String> {
        val env = linkedMapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
            "PATH" to "/opt/node/bin:/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "DEBIAN_FRONTEND" to "noninteractive",
            "TMPDIR" to "/tmp"
        )
        env.putAll(extraEnv)
        val command = mutableListOf(
            prootPath,
            "--kill-on-exit",
            "--link2symlink",
            "-0",
            "-r", rootfsPath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "$workspacePath:/root/workspace",
            "-w", "/root/workspace",
            "/usr/bin/env", "-i"
        )
        env.forEach { (key, value) -> command.add("$key=$value") }
        command.add("/bin/bash")
        command.add("-lc")
        command.add(guestCommand)
        return command
    }

    fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun isRelevantRouterLine(line: String): Boolean {
        val noisy = listOf(
            "[AUTH] Invalid API key",
            "No tray icon",
            "no graphical session",
            "better-sqlite3 unavailable"
        )
        return noisy.none { line.contains(it) }
    }

    fun stripAnsi(text: String): String {
        return text
            .replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
            .replace(Regex("\u001B\\][^\u0007]*(\u0007|\u001B\\\\)"), "")
            .replace("\r", "")
    }
}
