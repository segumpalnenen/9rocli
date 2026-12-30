package app.ninerocli

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalInputTest {

    @Test
    fun diffInsertAfterSentinel() {
        assertEquals(TerminalInputDiff(0, "halo"), terminalInputDiff(" ", " halo"))
    }

    @Test
    fun diffBackspaceDeletesSentinel() {
        assertEquals(TerminalInputDiff(1, ""), terminalInputDiff(" ", ""))
    }

    @Test
    fun diffReplaceAfterCommonPrefix() {
        assertEquals(TerminalInputDiff(2, "xy"), terminalInputDiff(" abc", " axy"))
    }

    @Test
    fun diffUnchanged() {
        assertEquals(TerminalInputDiff(0, ""), terminalInputDiff(" ", " "))
    }

    @Test
    fun diffNewlineInserted() {
        assertEquals(TerminalInputDiff(0, "\n"), terminalInputDiff(" ", " \n"))
    }
}
