package app.ninerocli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ClaudeSessionsTest {

    @Test
    fun parseSessionLinesReadsUserAssistantAndTool() {
        val lines = listOf(
            """{"type":"summary","summary":"Perbaiki build","leafUuid":"x"}""",
            """{"type":"user","sessionId":"abc","timestamp":"2026-12-30T10:00:00Z","message":{"role":"user","content":"Halo Claude"}}""",
            """{"type":"assistant","sessionId":"abc","timestamp":"2026-12-30T10:00:05Z","message":{"role":"assistant","content":[{"type":"text","text":"Halo juga"},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"ls"}}]}}""",
            """{"type":"user","sessionId":"abc","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"file.txt"}]}}""",
            """{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"Selesai."}]}}""",
            """bukan json""",
            """{"type":"user","isMeta":true,"message":{"role":"user","content":"meta"}}"""
        )
        val entries = ClaudeSessions.parseSessionLines(lines)
        assertEquals(4, entries.size)
        assertEquals("user", entries[0].role)
        assertEquals("Halo Claude", entries[0].text)
        assertEquals("assistant", entries[1].role)
        assertEquals("Halo juga", entries[1].text)
        assertEquals("tool", entries[2].role)
        assertEquals("Bash", entries[2].toolName)
        assertEquals("Selesai.", entries[3].text)
    }

    @Test
    fun parseStreamLineReadsDeltaAssistantToolAndResult() {
        val delta = ClaudeSessions.parseStreamLine(
            """{"type":"stream_event","event":{"type":"content_block_delta","delta":{"type":"text_delta","text":"Hal"}}}"""
        )
        assertEquals(listOf(StreamEvent.TextDelta("Hal")), delta)

        val assistant = ClaudeSessions.parseStreamLine(
            """{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"Jawaban"},{"type":"tool_use","name":"Read","input":{}}]}}"""
        )
        assertEquals(
            listOf(StreamEvent.AssistantText("Jawaban"), StreamEvent.ToolUse("Read")),
            assistant
        )

        val result = ClaudeSessions.parseStreamLine(
            """{"type":"result","subtype":"success","is_error":false,"result":"Jawaban final","session_id":"abc-123"}"""
        )
        assertTrue(result.contains(StreamEvent.ResultText("Jawaban final", false)))
        assertTrue(result.contains(StreamEvent.SessionId("abc-123")))
    }

    @Test
    fun parseStreamLineIgnoresGarbage() {
        assertTrue(ClaudeSessions.parseStreamLine("bukan json").isEmpty())
        assertTrue(ClaudeSessions.parseStreamLine("").isEmpty())
    }

    @Test
    fun buildClaudeCommandNewAndResume() {
        val fresh = ClaudeSessions.buildClaudeCommand("halo 'dunia'", "uuid-1", false, false)
        assertTrue(fresh.contains("--session-id 'uuid-1'"))
        assertTrue(fresh.contains("--output-format stream-json"))
        assertTrue(!fresh.contains("acceptEdits"))
        assertTrue(!fresh.contains("--model"))

        val resumed = ClaudeSessions.buildClaudeCommand("lanjut", "uuid-1", true, true)
        assertTrue(resumed.contains("--resume 'uuid-1'"))
        assertTrue(resumed.contains("--permission-mode acceptEdits"))
    }

    @Test
    fun cleanTitleTruncatesLongText() {
        val title = ClaudeSessions.cleanTitle("a".repeat(100))
        assertEquals(64, title.length)
        assertTrue(title.endsWith("..."))
    }

    @Test
    fun listSessionsScansAllProjectsNewestFirst() {
        val root = Files.createTempDirectory("9rocli-sessions").toFile()
        try {
            val projectA = File(root, "-root-workspace").apply { mkdirs() }
            val projectB = File(root, "-root-lain").apply { mkdirs() }
            val old = File(projectA, "lama.jsonl")
            old.writeText(
                "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Sesi lama\"}}"
            )
            old.setLastModified(1000L)
            val fresh = File(projectB, "baru.jsonl")
            fresh.writeText(
                "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Sesi baru\"}}"
            )
            fresh.setLastModified(2000L)
            File(projectA, "bukan-sesi.txt").writeText("abaikan")
            File(root, "di-akar.jsonl").writeText(
                "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Akar\"}}"
            )
            val subagents = File(projectA, "lama/subagents").apply { mkdirs() }
            File(subagents, "agen.jsonl").writeText(
                "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Subagen\"}}"
            )
            val sessions = ClaudeSessions.listSessions(root)
            assertEquals(listOf("baru", "lama"), sessions.map { it.id })
            assertEquals("Sesi baru", sessions[0].title)
        } finally {
            root.deleteRecursively()
        }
    }
}
