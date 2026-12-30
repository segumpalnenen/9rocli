package app.ninerocli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProotCommandTest {

    @Test
    fun buildContainsProotRootfsAndEnv() {
        val command = ProotCommand.build(
            "/data/files/runtime/proot",
            "/data/files/rootfs",
            "/data/files/workspace",
            "node --version",
            mapOf("ANTHROPIC_MODEL" to "kr/claude-sonnet-4.5")
        )
        assertEquals("/data/files/runtime/proot", command.first())
        assertTrue(command.contains("--kill-on-exit"))
        assertTrue(command.contains("--link2symlink"))
        assertTrue(command.contains("-0"))
        assertTrue(command.contains("/data/files/rootfs"))
        assertTrue(command.contains("/data/files/workspace:/root/workspace"))
        assertTrue(command.contains("HOME=/root"))
        assertTrue(command.contains("ANTHROPIC_MODEL=kr/claude-sonnet-4.5"))
        assertEquals("node --version", command.last())
    }

    @Test
    fun shellQuoteEscapesSingleQuote() {
        assertEquals("'a'\\''b'", ProotCommand.shellQuote("a'b"))
    }

    @Test
    fun stripAnsiRemovesColorCodes() {
        assertEquals("halo", ProotCommand.stripAnsi("\u001B[31mhalo\u001B[0m\r"))
    }
}
