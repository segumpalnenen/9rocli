package app.ninerocli

import java.io.File

data class ChatEntry(
    val role: String,
    val text: String,
    val toolName: String? = null,
    val timestamp: String = ""
)

data class SessionInfo(
    val id: String,
    val title: String,
    val lastModified: Long,
    val messageCount: Int,
    val file: File
)

sealed class StreamEvent {
    data class TextDelta(val text: String) : StreamEvent()
    data class AssistantText(val text: String) : StreamEvent()
    data class ToolUse(val name: String) : StreamEvent()
    data class ResultText(val text: String, val isError: Boolean) : StreamEvent()
    data class SessionId(val id: String) : StreamEvent()
}

object ClaudeSessions {

    fun listSessions(projectsDir: File): List<SessionInfo> {
        if (!projectsDir.isDirectory) return emptyList()
        val files = mutableListOf<File>()
        projectsDir.listFiles()?.forEach { project ->
            if (project.isDirectory) {
                project.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") }
                    ?.let { files.addAll(it) }
            }
        }
        return files.mapNotNull { file ->
            try {
                sessionInfo(file)
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.lastModified }
    }

    fun sessionInfo(file: File): SessionInfo {
        val lines = try {
            file.readLines()
        } catch (_: Exception) {
            emptyList()
        }
        var summary: String? = null
        var firstUser: String? = null
        for (line in lines) {
            val obj = MiniJson.parseObject(line) ?: continue
            if (obj["type"] == "summary") {
                val value = obj["summary"] as? String
                if (!value.isNullOrBlank()) summary = value
            }
            if (firstUser == null) {
                val entry = entriesFromLine(obj).firstOrNull { it.role == "user" }
                if (entry != null) firstUser = entry.text
            }
            if (summary != null && firstUser != null) break
        }
        val entries = parseSessionLines(lines)
        val title = cleanTitle(summary ?: firstUser ?: "Sesi tanpa judul")
        return SessionInfo(
            id = file.name.removeSuffix(".jsonl"),
            title = title,
            lastModified = file.lastModified(),
            messageCount = entries.count { it.role == "user" || it.role == "assistant" },
            file = file
        )
    }

    fun readEntries(file: File): List<ChatEntry> {
        if (!file.isFile) return emptyList()
        return try {
            parseSessionLines(file.readLines())
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseSessionLines(lines: List<String>): List<ChatEntry> {
        val result = mutableListOf<ChatEntry>()
        for (line in lines) {
            val obj = MiniJson.parseObject(line) ?: continue
            result.addAll(entriesFromLine(obj))
        }
        return result
    }

    private fun entriesFromLine(obj: Map<String, Any?>): List<ChatEntry> {
        val type = obj["type"] as? String ?: return emptyList()
        if (type != "user" && type != "assistant") return emptyList()
        if (obj["isMeta"] == true) return emptyList()
        val timestamp = obj["timestamp"] as? String ?: ""
        @Suppress("UNCHECKED_CAST")
        val message = obj["message"] as? Map<String, Any?> ?: return emptyList()
        val role = (message["role"] as? String) ?: type
        if (role != "user" && role != "assistant") return emptyList()
        return when (val content = message["content"]) {
            is String -> {
                val text = content.trim()
                if (text.isEmpty() || isSystemText(text)) emptyList()
                else listOf(ChatEntry(role, text, timestamp = timestamp))
            }
            is List<*> -> entriesFromBlocks(role, content, timestamp)
            else -> emptyList()
        }
    }

    private fun entriesFromBlocks(
        role: String,
        blocks: List<*>,
        timestamp: String
    ): List<ChatEntry> {
        val result = mutableListOf<ChatEntry>()
        val texts = mutableListOf<String>()
        for (block in blocks) {
            @Suppress("UNCHECKED_CAST")
            val map = block as? Map<String, Any?> ?: continue
            when (map["type"]) {
                "text" -> {
                    val text = (map["text"] as? String)?.trim().orEmpty()
                    if (text.isNotEmpty() && !isSystemText(text)) texts.add(text)
                }
                "tool_use" -> {
                    val name = (map["name"] as? String)?.takeIf { it.isNotBlank() } ?: "tool"
                    result.add(ChatEntry("tool", "", toolName = name, timestamp = timestamp))
                }
            }
        }
        if (texts.isNotEmpty()) {
            result.add(0, ChatEntry(role, texts.joinToString("\n\n"), timestamp = timestamp))
        }
        return result
    }

    private fun isSystemText(text: String): Boolean {
        return text.startsWith("<local-command") ||
            text.startsWith("<command-name>") ||
            text.startsWith("<command-message>") ||
            text.startsWith("<command-args>") ||
            text.startsWith("Caveat: The messages below")
    }

    fun cleanTitle(raw: String): String {
        val single = raw.replace(Regex("\\s+"), " ").trim()
        if (single.isEmpty()) return "Sesi tanpa judul"
        return if (single.length <= 64) single else single.take(61).trimEnd() + "..."
    }

    fun parseStreamLine(line: String): List<StreamEvent> {
        val obj = MiniJson.parseObject(line.trim()) ?: return emptyList()
        val events = mutableListOf<StreamEvent>()
        when (obj["type"]) {
            "system" -> {
                val id = obj["session_id"] as? String
                if (!id.isNullOrBlank()) events.add(StreamEvent.SessionId(id))
            }
            "stream_event" -> {
                @Suppress("UNCHECKED_CAST")
                val event = obj["event"] as? Map<String, Any?>
                @Suppress("UNCHECKED_CAST")
                val delta = event?.get("delta") as? Map<String, Any?>
                if (event?.get("type") == "content_block_delta" && delta?.get("type") == "text_delta") {
                    val text = delta["text"] as? String
                    if (!text.isNullOrEmpty()) events.add(StreamEvent.TextDelta(text))
                }
            }
            "assistant" -> {
                @Suppress("UNCHECKED_CAST")
                val message = obj["message"] as? Map<String, Any?>
                val content = message?.get("content")
                if (content is String && content.isNotBlank()) {
                    events.add(StreamEvent.AssistantText(content.trim()))
                } else if (content is List<*>) {
                    for (block in content) {
                        @Suppress("UNCHECKED_CAST")
                        val map = block as? Map<String, Any?> ?: continue
                        when (map["type"]) {
                            "text" -> {
                                val text = (map["text"] as? String)?.trim().orEmpty()
                                if (text.isNotEmpty()) events.add(StreamEvent.AssistantText(text))
                            }
                            "tool_use" -> {
                                val name = (map["name"] as? String)?.takeIf { it.isNotBlank() } ?: "tool"
                                events.add(StreamEvent.ToolUse(name))
                            }
                        }
                    }
                }
            }
            "result" -> {
                val text = (obj["result"] as? String)?.trim().orEmpty()
                val isError = obj["is_error"] == true || obj["subtype"] == "error"
                if (text.isNotEmpty() || isError) {
                    events.add(StreamEvent.ResultText(text, isError))
                }
                val id = obj["session_id"] as? String
                if (!id.isNullOrBlank()) events.add(StreamEvent.SessionId(id))
            }
        }
        return events
    }

    fun buildClaudeCommand(
        prompt: String,
        sessionId: String,
        resume: Boolean,
        acceptEdits: Boolean
    ): String {
        val builder = StringBuilder()
        builder.append("claude -p ").append(ProotCommand.shellQuote(prompt))
        builder.append(" --output-format stream-json --verbose --include-partial-messages")
        if (resume) {
            builder.append(" --resume ").append(ProotCommand.shellQuote(sessionId))
        } else {
            builder.append(" --session-id ").append(ProotCommand.shellQuote(sessionId))
        }
        if (acceptEdits) builder.append(" --permission-mode acceptEdits")
        return builder.toString()
    }

    fun buildTerminalCommand(resumeSessionId: String?, acceptEdits: Boolean): String {
        val builder = StringBuilder("exec claude")
        if (!resumeSessionId.isNullOrBlank()) {
            builder.append(" --resume ").append(ProotCommand.shellQuote(resumeSessionId))
        }
        if (acceptEdits) builder.append(" --permission-mode acceptEdits")
        return builder.toString()
    }

    fun withDashboardGuidance(error: String): String {
        val lower = error.lowercase()
        val authProblem = listOf(
            "401",
            "invalid api key",
            "authentication",
            "unauthorized",
            "api key"
        ).any { lower.contains(it) }
        if (!authProblem) return error
        return error.trimEnd() +
            "\n\nKey yang dipakai Claude belum diterima 9Router. Buka tab Dashboard, " +
            "lalu CLI Tools, Claude Code, Apply supaya key asli tertulis, kemudian kirim lagi."
    }
}
