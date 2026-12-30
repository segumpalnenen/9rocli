package app.ninerocli

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class RuntimeManager(context: Context) {

    val filesDir: File = context.filesDir
    val nativeLibDir: String = context.applicationInfo.nativeLibraryDir
    val runtimeDir = File(filesDir, "runtime")
    val rootfsDir = File(filesDir, "rootfs")
    val workspaceDir = File(filesDir, "workspace")
    val markerDir = File(filesDir, "markers")
    val downloadDir = File(context.cacheDir, "downloads")
    val tmpDir = File(filesDir, "tmp")
    val prootFile = File(runtimeDir, "proot")
    val loaderFile = File(runtimeDir, "loader")
    val libDir = File(runtimeDir, "lib")

    data class Component(
        val name: String,
        val url: String,
        val sha256: String,
        val fileName: String
    )

    companion object {
        val PROOT = Component(
            "proot 5.1.107.106",
            "https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.106_aarch64.deb",
            "0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa",
            "proot_5.1.107.106_aarch64.deb"
        )
        val LIBTALLOC = Component(
            "libtalloc 2.6.0",
            "https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb",
            "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d",
            "libtalloc_2.6.0_aarch64.deb"
        )
        val LIBSHMEM = Component(
            "libandroid-shmem 0.7",
            "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb",
            "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
            "libandroid-shmem_0.7_aarch64.deb"
        )
        val ROOTFS = Component(
            "Ubuntu Base 24.04.3 arm64",
            "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz",
            "7b2dced6dd56ad5e4a813fa25c8de307b655fdabc6ea9213175a92c48dabb048",
            "ubuntu-base-24.04.3-base-arm64.tar.gz"
        )
        val NODE = Component(
            "Node.js 22.14.0 linux-arm64",
            "https://nodejs.org/dist/v22.14.0/node-v22.14.0-linux-arm64.tar.xz",
            "08bfbf538bad0e8cbb0269f0173cca28d705874a67a22f60b57d99dc99e30050",
            "node-v22.14.0-linux-arm64.tar.xz"
        )
        val STAGES = listOf("komponen", "rootfs", "paket", "node", "9router", "claude")
        val STAGE_LABELS = mapOf(
            "komponen" to "Komponen PRoot",
            "rootfs" to "Ubuntu ARM64",
            "paket" to "Paket dasar",
            "node" to "Node.js",
            "9router" to "9Router",
            "claude" to "Claude CLI"
        )
    }

    fun ensureDirs() {
        listOf(runtimeDir, libDir, rootfsDir, workspaceDir, markerDir, downloadDir, tmpDir)
            .forEach { it.mkdirs() }
    }

    fun isInstalled(): Boolean {
        return STAGES.all { marker(it).exists() } && prootFile.exists()
    }

    fun installedStageCount(): Int {
        return STAGES.count { marker(it).exists() }
    }

    fun installedStages(): List<String> {
        return STAGES.filter { marker(it).exists() }
    }

    fun claudeProjectsDir(): File {
        return File(rootfsDir, "root/.claude/projects")
    }

    fun sessionFile(sessionId: String): File {
        return File(claudeProjectsDir(), "-root-workspace/$sessionId.jsonl")
    }

    fun ensureClaudeSettings() {
        try {
            val settingsFile = File(rootfsDir, "root/.claude/settings.json")
            if (settingsFile.isFile) {
                val existing = MiniJson.parseObject(settingsFile.readText()) ?: return
                @Suppress("UNCHECKED_CAST")
                val env = existing["env"] as? Map<String, Any?>
                if (!env.isNullOrEmpty() && env.containsKey("ANTHROPIC_BASE_URL")) return
                val merged = linkedMapOf<String, Any?>()
                merged.putAll(existing)
                val mergedEnv = linkedMapOf<String, Any?>()
                if (env != null) mergedEnv.putAll(env)
                if (!mergedEnv.containsKey("ANTHROPIC_BASE_URL")) {
                    mergedEnv["ANTHROPIC_BASE_URL"] = "http://127.0.0.1:20128"
                }
                if (!mergedEnv.containsKey("ANTHROPIC_AUTH_TOKEN")) {
                    mergedEnv["ANTHROPIC_AUTH_TOKEN"] = "9rocli-local"
                }
                merged["env"] = mergedEnv
                settingsFile.writeText(MiniJson.stringify(merged) + "\n")
            } else {
                settingsFile.parentFile?.mkdirs()
                val settings = linkedMapOf<String, Any?>(
                    "env" to linkedMapOf<String, Any?>(
                        "ANTHROPIC_BASE_URL" to "http://127.0.0.1:20128",
                        "ANTHROPIC_AUTH_TOKEN" to "9rocli-local"
                    )
                )
                settingsFile.writeText(MiniJson.stringify(settings) + "\n")
            }
        } catch (_: Exception) {
        }
    }

    private fun marker(stage: String): File = File(markerDir, "$stage.done")

    fun install(onLine: (String) -> Unit) {
        ensureDirs()
        stage("komponen", onLine) { installComponents(onLine) }
        stage("rootfs", onLine) { installRootfs(onLine) }
        stage("paket", onLine) {
            runGuestChecked(
                "apt-get -o APT::Sandbox::User=root update && " +
                    "apt-get -o APT::Sandbox::User=root install -y --no-install-recommends " +
                    "ca-certificates curl git ripgrep xz-utils procps && curl --version | head -1 && git --version",
                onLine
            )
        }
        stage("node", onLine) { installNode(onLine) }
        stage("9router", onLine) {
            runGuestChecked(
                "npm install -g 9router && (9router --version || 9router --help | head -5)",
                onLine
            )
        }
        stage("claude", onLine) {
            runGuestChecked(
                "curl -fsSL https://claude.ai/install.sh | bash && claude --version",
                onLine
            )
        }
        onLine("Runtime selesai dipasang.")
    }

    private fun stage(name: String, onLine: (String) -> Unit, block: () -> Unit) {
        if (marker(name).exists()) {
            onLine("Tahap $name sudah selesai, dilewati.")
            return
        }
        AppState.installStage = name
        onLine("=== Tahap $name ===")
        block()
        marker(name).writeText(System.currentTimeMillis().toString())
        AppState.installedStages = installedStages()
        onLine("Tahap $name selesai.")
    }

    private fun installComponents(onLine: (String) -> Unit) {
        val prootDeb = download(PROOT, onLine)
        val tallocDeb = download(LIBTALLOC, onLine)
        val shmemDeb = download(LIBSHMEM, onLine)
        val prefix = "data/data/com.termux/files/usr"
        TarExtractor.extractDebData(
            prootDeb, runtimeDir,
            mapOf(
                "$prefix/bin/proot" to "proot",
                "$prefix/libexec/proot/loader" to "loader"
            )
        )
        TarExtractor.extractDebData(
            tallocDeb, runtimeDir,
            mapOf("$prefix/lib/libtalloc.so.2.6.0" to "lib/libtalloc.so.2")
        )
        TarExtractor.extractDebData(
            shmemDeb, runtimeDir,
            mapOf("$prefix/lib/libandroid-shmem.so" to "lib/libandroid-shmem.so")
        )
        prootFile.setExecutable(true, false)
        loaderFile.setExecutable(true, false)
        check(prootFile.exists() && loaderFile.exists()) { "proot atau loader tidak ditemukan setelah ekstrak" }
        onLine("proot siap: ${prootFile.length()} byte")
    }

    private fun installRootfs(onLine: (String) -> Unit) {
        val archive = download(ROOTFS, onLine)
        onLine("Mengekstrak rootfs Ubuntu...")
        TarExtractor.extractGzip(archive, rootfsDir) { onLine(it) }
        File(rootfsDir, "root/workspace").mkdirs()
        File(rootfsDir, "tmp").mkdirs()
        File(rootfsDir, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(rootfsDir, "etc/hostname").writeText("9rocli\n")
        File(rootfsDir, "etc/hosts").writeText("127.0.0.1 localhost 9rocli\n::1 localhost\n")
        check(File(rootfsDir, "usr/bin/bash").exists()) { "bash tidak ditemukan di rootfs" }
        onLine("Rootfs siap.")
    }

    private fun installNode(onLine: (String) -> Unit) {
        val archive = download(NODE, onLine)
        val guestArchive = File(rootfsDir, "root/node.tar.xz")
        guestArchive.parentFile?.mkdirs()
        archive.copyTo(guestArchive, overwrite = true)
        runGuestChecked(
            "mkdir -p /opt/node && tar -xJf /root/node.tar.xz -C /opt/node --strip-components=1 && " +
                "rm -f /root/node.tar.xz && node --version && npm --version",
            onLine
        )
    }

    fun download(component: Component, onLine: (String) -> Unit): File {
        ensureDirs()
        val target = File(downloadDir, component.fileName)
        if (target.exists() && sha256(target) == component.sha256) {
            onLine("${component.name} sudah terunduh: ${target.length()} byte")
            return target
        }
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                onLine("Mengunduh ${component.name} (percobaan ${attempt + 1} dari 3)")
                downloadOnce(component, target, onLine)
                val actual = sha256(target)
                check(actual == component.sha256) {
                    "SHA256 ${component.name} tidak cocok: $actual"
                }
                onLine("${component.name} terunduh dan SHA256 cocok: ${target.length()} byte")
                return target
            } catch (error: Exception) {
                lastError = error
                onLine("Unduhan ${component.name} gagal: ${error.message}")
                target.delete()
            }
        }
        throw IllegalStateException("Gagal mengunduh ${component.name}: ${lastError?.message}")
    }

    private fun downloadOnce(component: Component, target: File, onLine: (String) -> Unit) {
        var url = URL(component.url)
        var connection: HttpURLConnection
        var redirects = 0
        while (true) {
            connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "9Rocli/0.2 Android")
            val code = connection.responseCode
            if (code in 301..308) {
                val location = connection.getHeaderField("Location")
                    ?: throw IllegalStateException("Redirect tanpa Location dari $url")
                connection.disconnect()
                url = URL(url, location)
                redirects++
                check(redirects <= 5) { "Terlalu banyak redirect" }
                continue
            }
            check(code == 200) { "HTTP $code dari $url" }
            break
        }
        val total = connection.contentLengthLong
        val part = File(target.parentFile, target.name + ".part")
        connection.inputStream.use { input ->
            part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var lastReport = 0L
                val reportStep = if (total > 0) maxOf(1024L * 1024, total / 20) else 2L * 1024 * 1024
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (done - lastReport >= reportStep && (total <= 0 || done < total)) {
                        lastReport = done
                        val progress =
                            if (total > 0) "${component.name}: $done dari $total byte"
                            else "${component.name}: $done byte"
                        AppState.installProgress = progress
                        onLine(progress)
                    }
                }
                AppState.installProgress =
                    if (total > 0) "${component.name}: $done dari $total byte"
                    else "${component.name}: $done byte"
            }
        }
        connection.disconnect()
        if (target.exists()) target.delete()
        check(part.renameTo(target)) { "Gagal memindahkan hasil unduhan ${component.name}" }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun startGuestProcess(
        guestCommand: String,
        extraEnv: Map<String, String> = emptyMap(),
        keepStdinOpen: Boolean = false
    ): Process {
        ensureDirs()
        val command = ProotCommand.build(
            prootFile.absolutePath,
            rootfsDir.absolutePath,
            workspaceDir.absolutePath,
            guestCommand,
            extraEnv
        )
        val builder = ProcessBuilder(command)
        builder.redirectErrorStream(true)
        val env = builder.environment()
        env["LD_LIBRARY_PATH"] = libDir.absolutePath
        env["PROOT_LOADER"] = loaderFile.absolutePath
        env["PROOT_TMP_DIR"] = tmpDir.absolutePath
        env["HOME"] = filesDir.absolutePath
        env["TERM"] = "xterm-256color"
        env["PATH"] = "/system/bin:/system/xbin"
        val process = builder.start()
        if (!keepStdinOpen) {
            try {
                process.outputStream.close()
            } catch (_: Exception) {
            }
        }
        return process
    }

    fun startPtyProcess(guestCommand: String, cols: Int, rows: Int): Process {
        ensureDirs()
        val helper = File(nativeLibDir, "libptyhelper.so")
        check(helper.exists()) { "helper PTY tidak ditemukan di ${helper.absolutePath}" }
        val guest = ProotCommand.build(
            prootFile.absolutePath,
            rootfsDir.absolutePath,
            workspaceDir.absolutePath,
            guestCommand
        )
        val command = listOf(
            helper.absolutePath,
            cols.coerceIn(10, 300).toString(),
            rows.coerceIn(3, 200).toString(),
            "--"
        ) + guest
        val builder = ProcessBuilder(command)
        builder.redirectErrorStream(false)
        val env = builder.environment()
        env["LD_LIBRARY_PATH"] = libDir.absolutePath
        env["PROOT_LOADER"] = loaderFile.absolutePath
        env["PROOT_TMP_DIR"] = tmpDir.absolutePath
        env["HOME"] = filesDir.absolutePath
        env["TERM"] = "xterm-256color"
        env["PATH"] = "/system/bin:/system/xbin"
        return builder.start()
    }

    fun runGuest(
        guestCommand: String,
        extraEnv: Map<String, String> = emptyMap(),
        onLine: (String) -> Unit,
        registerProcess: ((Process?) -> Unit)? = null
    ): Int {
        val process = startGuestProcess(guestCommand, extraEnv)
        registerProcess?.invoke(process)
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { onLine(ProotCommand.stripAnsi(it)) }
            }
            return process.waitFor()
        } finally {
            registerProcess?.invoke(null)
        }
    }

    fun runGuestRaw(
        guestCommand: String,
        extraEnv: Map<String, String> = emptyMap(),
        onLine: (String) -> Unit,
        registerProcess: ((Process?) -> Unit)? = null
    ): Int {
        val process = startGuestProcess(guestCommand, extraEnv)
        registerProcess?.invoke(process)
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { onLine(it) }
            }
            return process.waitFor()
        } finally {
            registerProcess?.invoke(null)
        }
    }

    private fun runGuestChecked(guestCommand: String, onLine: (String) -> Unit) {
        val code = runGuest(guestCommand, onLine = onLine)
        check(code == 0) { "Perintah guest gagal, kode keluar $code: $guestCommand" }
    }

    fun killGuestByPattern(pattern: String) {
        try {
            val process = startGuestProcess("pkill -f ${ProotCommand.shellQuote(pattern)} || true")
            process.inputStream.readBytes()
            process.waitFor()
        } catch (_: Exception) {
        }
    }
}
