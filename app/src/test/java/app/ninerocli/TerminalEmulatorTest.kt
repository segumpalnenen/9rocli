package app.ninerocli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {

    @Test
    fun plainTextAndNewline() {
        val term = TerminalEmulator(20, 5)
        term.feedText("halo\r\ndunia")
        val lines = term.screenText().lines()
        assertEquals("halo", lines[0])
        assertEquals("dunia", lines[1])
        assertEquals(5, term.cursorX)
        assertEquals(1, term.cursorY)
    }

    @Test
    fun wrapAtLastColumn() {
        val term = TerminalEmulator(10, 4)
        term.feedText("0123456789AB")
        val lines = term.screenText().lines()
        assertEquals("0123456789", lines[0])
        assertEquals("AB", lines[1])
    }

    @Test
    fun sgrColorsAndAttributes() {
        val term = TerminalEmulator(20, 3)
        term.feedText("\u001B[1;31mmerah\u001B[0m biasa")
        val snapshot = term.snapshot(0)
        val first = snapshot.lines[0][0]
        assertEquals(TerminalEmulator.palette(1), first.fg)
        assertTrue(first.flags and TerminalEmulator.FLAG_BOLD != 0)
        val plain = snapshot.lines[0][6]
        assertEquals(TerminalEmulator.DEFAULT_FG, plain.fg)
        assertEquals(0, plain.flags)
    }

    @Test
    fun sgr256AndTruecolor() {
        val term = TerminalEmulator(20, 3)
        term.feedText("\u001B[38;5;196mA\u001B[48;2;10;20;30mB\u001B[38:2::1:2:3mC")
        val line = term.snapshot(0).lines[0]
        assertEquals(TerminalEmulator.palette(196), line[0].fg)
        assertEquals(TerminalEmulator.rgb(10, 20, 30), line[1].bg)
        assertEquals(TerminalEmulator.rgb(1, 2, 3), line[2].fg)
    }

    @Test
    fun cursorMovementAndEraseLine() {
        val term = TerminalEmulator(20, 5)
        term.feedText("baris satu\r\nbaris dua\r\nbaris tiga")
        term.feedText("\u001B[2;1H\u001B[Kbaru")
        val lines = term.screenText().lines()
        assertEquals("baris satu", lines[0])
        assertEquals("baru", lines[1])
        assertEquals("baris tiga", lines[2])
    }

    @Test
    fun eraseDisplayAndHome() {
        val term = TerminalEmulator(20, 5)
        term.feedText("isi lama\r\nlainnya")
        term.feedText("\u001B[2J\u001B[Hbaru")
        assertEquals("baru", term.screenText())
        assertEquals(4, term.cursorX)
        assertEquals(0, term.cursorY)
    }

    @Test
    fun altScreenRestoresMain() {
        val term = TerminalEmulator(20, 5)
        term.feedText("layar utama")
        term.feedText("\u001B[?1049h")
        term.feedText("layar alt")
        assertEquals("layar alt", term.screenText())
        term.feedText("\u001B[?1049l")
        assertEquals("layar utama", term.screenText())
    }

    @Test
    fun scrollRegion() {
        val term = TerminalEmulator(10, 5)
        term.feedText("a\r\nb\r\nc\r\nd\r\ne")
        term.feedText("\u001B[2;4r\u001B[4;1H\n")
        val lines = term.screenText().lines()
        assertEquals("a", lines[0])
        assertEquals("c", lines[1])
        assertEquals("d", lines[2])
        assertEquals("", lines[3])
        assertEquals("e", lines[4])
    }

    @Test
    fun insertAndDeleteLines() {
        val term = TerminalEmulator(10, 5)
        term.feedText("satu\r\ndua\r\ntiga")
        term.feedText("\u001B[2;1H\u001B[L")
        var lines = term.screenText().lines()
        assertEquals("satu", lines[0])
        assertEquals("", lines[1])
        assertEquals("dua", lines[2])
        assertEquals("tiga", lines[3])
        term.feedText("\u001B[2;1H\u001B[M")
        lines = term.screenText().lines()
        assertEquals("dua", lines[1])
        assertEquals("tiga", lines[2])
    }

    @Test
    fun insertAndDeleteChars() {
        val term = TerminalEmulator(10, 3)
        term.feedText("abcdef")
        term.feedText("\u001B[1;3H\u001B[2@")
        assertEquals("ab  cdef", term.screenText().lines()[0])
        term.feedText("\u001B[1;3H\u001B[2P")
        assertEquals("abcdef", term.screenText().lines()[0])
    }

    @Test
    fun saveRestoreCursor() {
        val term = TerminalEmulator(20, 5)
        term.feedText("abc\u001B7\r\nxyz\u001B8!")
        val lines = term.screenText().lines()
        assertEquals("abc!", lines[0])
        assertEquals("xyz", lines[1])
    }

    @Test
    fun wideAndCombiningCharacters() {
        val term = TerminalEmulator(10, 3)
        term.feedText("a\u4E2Db")
        val line = term.snapshot(0).lines[0]
        assertEquals("a", line[0].text)
        assertEquals("\u4E2D", line[1].text)
        assertEquals(2, line[1].width)
        assertEquals(0, line[2].width)
        assertEquals("b", line[3].text)
        val term2 = TerminalEmulator(10, 3)
        term2.feedText("e\u0301x")
        val line2 = term2.snapshot(0).lines[0]
        assertEquals("e\u0301", line2[0].text)
        assertEquals("x", line2[1].text)
    }

    @Test
    fun scrollbackAndSnapshotOffset() {
        val term = TerminalEmulator(10, 3)
        term.feedText("1\r\n2\r\n3\r\n4\r\n5")
        val bottom = term.snapshot(0)
        assertEquals("3", bottom.lines[0][0].text)
        assertEquals("5", bottom.lines[2][0].text)
        assertEquals(2, bottom.scrollbackSize)
        val scrolled = term.snapshot(2)
        assertEquals("1", scrolled.lines[0][0].text)
        assertFalse(scrolled.cursorVisible)
    }

    @Test
    fun modesTracked() {
        val term = TerminalEmulator(20, 5)
        term.feedText("\u001B[?1h\u001B[?2004h\u001B[?25l")
        assertTrue(term.appCursorKeys)
        assertTrue(term.bracketedPaste)
        assertFalse(term.cursorVisible)
        term.feedText("\u001B[?1l\u001B[?2004l\u001B[?25h")
        assertFalse(term.appCursorKeys)
        assertFalse(term.bracketedPaste)
        assertTrue(term.cursorVisible)
    }

    @Test
    fun oscAndCharsetIgnoredSafely() {
        val term = TerminalEmulator(20, 3)
        term.feedText("\u001B]0;Judul Jendela\u0007halo")
        assertEquals("halo", term.screenText())
        term.feedText("\r\n\u001B(0qqqq\u001B(B")
        assertEquals("\u2500\u2500\u2500\u2500", term.screenText().lines()[1])
    }

    @Test
    fun utf8SplitAcrossChunks() {
        val term = TerminalEmulator(20, 3)
        val bytes = "héllo".toByteArray(Charsets.UTF_8)
        term.feed(bytes.copyOfRange(0, 2))
        term.feed(bytes.copyOfRange(2, bytes.size))
        assertEquals("héllo", term.screenText())
    }

    @Test
    fun terminalQueriesAnswered() {
        val term = TerminalEmulator(80, 24)
        val responses = mutableListOf<String>()
        term.onResponse = { responses.add(it) }
        term.feedText("\u001B[c\u001B[6n\u001B[18t\u001B[?u\u001B[>1u")
        assertEquals(
            listOf("\u001B[?62;22c", "\u001B[1;1R", "\u001B[8;24;80t", "\u001B[?0u"),
            responses
        )
    }

    @Test
    fun terminalCommandBuilder() {
        assertEquals("exec claude", ClaudeSessions.buildTerminalCommand(null, false))
        assertEquals(
            "exec claude --resume 'abc-123' --permission-mode acceptEdits",
            ClaudeSessions.buildTerminalCommand("abc-123", true)
        )
    }
}
