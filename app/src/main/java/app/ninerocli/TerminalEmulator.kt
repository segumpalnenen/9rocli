package app.ninerocli

data class TermCell(
    var text: String = " ",
    var fg: Int = TerminalEmulator.DEFAULT_FG,
    var bg: Int = TerminalEmulator.DEFAULT_BG,
    var flags: Int = 0,
    var width: Int = 1
)

data class TermSnapshot(
    val lines: List<List<TermCell>>,
    val cursorX: Int,
    val cursorY: Int,
    val cursorVisible: Boolean,
    val scrollbackSize: Int
)

class TerminalEmulator(initialCols: Int, initialRows: Int) {

    var cols: Int = initialCols.coerceIn(10, 300)
        private set
    var rows: Int = initialRows.coerceIn(3, 200)
        private set
    var cursorX: Int = 0
        private set
    var cursorY: Int = 0
        private set
    var cursorVisible: Boolean = true
        private set
    var appCursorKeys: Boolean = false
        private set
    var bracketedPaste: Boolean = false
        private set
    var version: Long = 0
        private set
    var onResponse: ((String) -> Unit)? = null

    private var mainGrid: Array<Array<TermCell>> = blankGrid(cols, rows)
    private var altGrid: Array<Array<TermCell>> = blankGrid(cols, rows)
    private var usingAlt: Boolean = false
    private val scrollback = ArrayDeque<Array<TermCell>>()
    private var scrollTop: Int = 0
    private var scrollBottom: Int = rows - 1
    private var curFg: Int = DEFAULT_FG
    private var curBg: Int = DEFAULT_BG
    private var curFlags: Int = 0
    private var pendingWrap: Boolean = false
    private var insertMode: Boolean = false
    private var originMode: Boolean = false
    private var autoWrap: Boolean = true
    private var newlineMode: Boolean = false
    private var charsetG0: Char = 'B'
    private var charsetG1: Char = 'B'
    private var activeCharset: Int = 0
    private var lastPrintX: Int = -1
    private var lastPrintY: Int = -1
    private var lastPrintedText: String = ""

    private data class SavedCursor(
        val x: Int, val y: Int, val fg: Int, val bg: Int, val flags: Int,
        val charsetG0: Char, val charsetG1: Char, val activeCharset: Int,
        val pendingWrap: Boolean, val originMode: Boolean
    )

    private var savedMain: SavedCursor? = null
    private var savedAlt: SavedCursor? = null

    private var state: Int = STATE_GROUND
    private val csiParams = StringBuilder()
    private var csiPrivate: Boolean = false
    private var escIntermediates: String = ""
    private var utf8Remaining: Int = 0
    private var utf8Codepoint: Int = 0
    private var utf8Min: Int = 0

    private fun grid(): Array<Array<TermCell>> = if (usingAlt) altGrid else mainGrid

    private fun blankCell(): TermCell = TermCell(" ", curFg, curBg, 0, 1)

    private fun erasedCell(): TermCell = TermCell(" ", DEFAULT_FG, curBg, 0, 1)

    @Synchronized
    fun feed(bytes: ByteArray, length: Int = bytes.size) {
        val limit = minOf(length, bytes.size)
        for (i in 0 until limit) {
            processByte(bytes[i].toInt() and 0xFF)
        }
        version++
    }

    @Synchronized
    fun feedText(text: String) {
        feed(text.toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun resize(newCols: Int, newRows: Int) {
        val targetCols = newCols.coerceIn(10, 300)
        val targetRows = newRows.coerceIn(3, 200)
        if (targetCols == cols && targetRows == rows) return
        mainGrid = resized(mainGrid, targetCols, targetRows)
        altGrid = resized(altGrid, targetCols, targetRows)
        cols = targetCols
        rows = targetRows
        scrollTop = 0
        scrollBottom = rows - 1
        cursorX = cursorX.coerceIn(0, cols - 1)
        cursorY = cursorY.coerceIn(0, rows - 1)
        pendingWrap = false
        version++
    }

    private fun resized(old: Array<Array<TermCell>>, newCols: Int, newRows: Int): Array<Array<TermCell>> {
        val result = blankGrid(newCols, newRows)
        val copyRows = minOf(old.size, newRows)
        for (y in 0 until copyRows) {
            val copyCols = minOf(old[y].size, newCols)
            for (x in 0 until copyCols) {
                result[y][x] = old[y][x].copy()
            }
        }
        return result
    }

    @Synchronized
    fun snapshot(scrollOffset: Int): TermSnapshot {
        val screen = grid()
        val total = scrollback.size + rows
        val offset = scrollOffset.coerceIn(0, scrollback.size)
        val start = total - rows - offset
        val lines = ArrayList<List<TermCell>>(rows)
        for (row in 0 until rows) {
            val index = start + row
            val source: Array<TermCell>? = when {
                index < 0 -> null
                index < scrollback.size -> scrollback[index]
                else -> screen.getOrNull(index - scrollback.size)
            }
            val line = ArrayList<TermCell>(cols)
            for (x in 0 until cols) {
                line.add(source?.getOrNull(x)?.copy() ?: TermCell())
            }
            lines.add(line)
        }
        return TermSnapshot(
            lines = lines,
            cursorX = cursorX,
            cursorY = cursorY,
            cursorVisible = cursorVisible && offset == 0,
            scrollbackSize = scrollback.size
        )
    }

    @Synchronized
    fun screenText(): String {
        return grid().joinToString("\n") { line ->
            line.joinToString("") { it.text }.trimEnd()
        }.trimEnd()
    }

    private fun processByte(byte: Int) {
        when (state) {
            STATE_GROUND -> processGround(byte)
            STATE_ESC -> processEsc(byte)
            STATE_CSI -> processCsi(byte)
            STATE_OSC -> {
                if (byte == 0x07) state = STATE_GROUND
                else if (byte == 0x1B) state = STATE_OSC_ESC
            }
            STATE_OSC_ESC -> {
                state = STATE_GROUND
                if (byte != 0x5C) processEsc(byte)
            }
            STATE_STRING -> {
                if (byte == 0x07) state = STATE_GROUND
                else if (byte == 0x1B) state = STATE_STRING_ESC
            }
            STATE_STRING_ESC -> {
                state = STATE_GROUND
                if (byte != 0x5C) processEsc(byte)
            }
            STATE_CHARSET -> {
                designateCharset(byte.toChar())
                state = STATE_GROUND
            }
        }
    }

    private fun processGround(byte: Int) {
        if (utf8Remaining > 0) {
            if (byte in 0x80..0xBF) {
                utf8Codepoint = (utf8Codepoint shl 6) or (byte and 0x3F)
                utf8Remaining--
                if (utf8Remaining == 0) {
                    val cp = utf8Codepoint
                    if (cp >= utf8Min && cp <= 0x10FFFF && cp !in 0xD800..0xDFFF) {
                        printCodepoint(cp)
                    } else {
                        printCodepoint(0xFFFD)
                    }
                }
                return
            }
            utf8Remaining = 0
            printCodepoint(0xFFFD)
        }
        when {
            byte == 0x1B -> {
                state = STATE_ESC
                escIntermediates = ""
            }
            byte == 0x0D -> {
                cursorX = 0
                pendingWrap = false
            }
            byte == 0x0A || byte == 0x0B || byte == 0x0C -> {
                if (newlineMode) cursorX = 0
                indexDown()
                pendingWrap = false
            }
            byte == 0x08 -> {
                if (cursorX > 0) cursorX--
                pendingWrap = false
            }
            byte == 0x09 -> {
                val next = ((cursorX / 8) + 1) * 8
                cursorX = minOf(next, cols - 1)
                pendingWrap = false
            }
            byte == 0x0E -> activeCharset = 1
            byte == 0x0F -> activeCharset = 0
            byte < 0x20 || byte == 0x7F -> Unit
            byte < 0x80 -> printCodepoint(byte)
            byte in 0xC2..0xDF -> {
                utf8Remaining = 1
                utf8Codepoint = byte and 0x1F
                utf8Min = 0x80
            }
            byte in 0xE0..0xEF -> {
                utf8Remaining = 2
                utf8Codepoint = byte and 0x0F
                utf8Min = 0x800
            }
            byte in 0xF0..0xF4 -> {
                utf8Remaining = 3
                utf8Codepoint = byte and 0x07
                utf8Min = 0x10000
            }
            else -> printCodepoint(0xFFFD)
        }
    }

    private fun processEsc(byte: Int) {
        when {
            byte in 0x20..0x2F -> {
                escIntermediates += byte.toChar()
                if (escIntermediates == "(" || escIntermediates == ")" ||
                    escIntermediates == "*" || escIntermediates == "+"
                ) {
                    state = STATE_CHARSET
                }
            }
            byte == 0x5B && escIntermediates.isEmpty() -> {
                state = STATE_CSI
                csiParams.setLength(0)
                csiPrivate = false
            }
            byte == 0x5D && escIntermediates.isEmpty() -> state = STATE_OSC
            (byte == 0x50 || byte == 0x58 || byte == 0x5E || byte == 0x5F) &&
                escIntermediates.isEmpty() -> state = STATE_STRING
            else -> {
                state = STATE_GROUND
                handleEscFinal(byte.toChar())
            }
        }
    }

    private fun designateCharset(charset: Char) {
        when (escIntermediates) {
            "(" -> charsetG0 = charset
            ")" -> charsetG1 = charset
        }
        escIntermediates = ""
    }

    private fun handleEscFinal(final: Char) {
        when {
            escIntermediates == "#" && final == '8' -> {
                val screen = grid()
                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        screen[y][x] = TermCell("E", curFg, curBg, curFlags, 1)
                    }
                }
            }
            escIntermediates.isNotEmpty() -> Unit
            final == '7' -> saveCursor()
            final == '8' -> restoreCursor()
            final == 'c' -> resetAll()
            final == 'D' -> {
                indexDown()
                pendingWrap = false
            }
            final == 'E' -> {
                cursorX = 0
                indexDown()
                pendingWrap = false
            }
            final == 'M' -> {
                reverseIndex()
                pendingWrap = false
            }
            final == '=' || final == '>' -> Unit
            else -> Unit
        }
        escIntermediates = ""
    }

    private fun processCsi(byte: Int) {
        when {
            byte in 0x30..0x3F -> {
                if (byte == 0x3F && csiParams.isEmpty()) {
                    csiPrivate = true
                } else {
                    csiParams.append(byte.toChar())
                }
            }
            byte in 0x20..0x2F -> escIntermediates += byte.toChar()
            byte in 0x40..0x7E -> {
                state = STATE_GROUND
                handleCsi(byte.toChar(), csiParams.toString(), csiPrivate, escIntermediates)
                escIntermediates = ""
            }
            byte == 0x1B -> {
                state = STATE_ESC
                escIntermediates = ""
            }
            else -> Unit
        }
    }

    private fun parseParams(raw: String): List<List<Int>> {
        if (raw.isEmpty()) return emptyList()
        return raw.split(';').map { part ->
            if (part.isEmpty()) listOf(0)
            else part.split(':').map { it.toIntOrNull() ?: 0 }
        }
    }

    private fun param(params: List<List<Int>>, index: Int, default: Int): Int {
        val value = params.getOrNull(index)?.firstOrNull() ?: return default
        return if (value == 0) default else value
    }

    private fun handleCsi(final: Char, raw: String, private: Boolean, intermediates: String) {
        if (raw.startsWith(">") || raw.startsWith("<") || raw.startsWith("=")) {
            if (final == 'c' && raw.startsWith(">")) {
                onResponse?.invoke("\u001B[>0;0;0c")
            }
            return
        }
        val params = parseParams(raw)
        if (intermediates == "$" && final == 'p') {
            val mode = params.getOrNull(0)?.firstOrNull() ?: 0
            val value = when (mode) {
                1 -> if (appCursorKeys) 1 else 2
                7 -> if (autoWrap) 1 else 2
                25 -> if (cursorVisible) 1 else 2
                47, 1047, 1049 -> if (usingAlt) 1 else 2
                2004 -> if (bracketedPaste) 1 else 2
                else -> 0
            }
            val prefix = if (private) "?" else ""
            onResponse?.invoke("\u001B[$prefix$mode;$value\$y")
            return
        }
        if (intermediates.isNotEmpty()) return
        when (final) {
            'A' -> {
                cursorY = maxOf(scrollTopLimit(), cursorY - param(params, 0, 1))
                pendingWrap = false
            }
            'B' -> {
                cursorY = minOf(scrollBottomLimit(), cursorY + param(params, 0, 1))
                pendingWrap = false
            }
            'C', 'a' -> {
                cursorX = minOf(cols - 1, cursorX + param(params, 0, 1))
                pendingWrap = false
            }
            'D' -> {
                cursorX = maxOf(0, cursorX - param(params, 0, 1))
                pendingWrap = false
            }
            'E' -> {
                cursorY = minOf(scrollBottomLimit(), cursorY + param(params, 0, 1))
                cursorX = 0
                pendingWrap = false
            }
            'F' -> {
                cursorY = maxOf(scrollTopLimit(), cursorY - param(params, 0, 1))
                cursorX = 0
                pendingWrap = false
            }
            'G', '`' -> {
                cursorX = (param(params, 0, 1) - 1).coerceIn(0, cols - 1)
                pendingWrap = false
            }
            'H', 'f' -> {
                val row = param(params, 0, 1) - 1
                val col = param(params, 1, 1) - 1
                cursorY = if (originMode) {
                    (scrollTop + row).coerceIn(scrollTop, scrollBottom)
                } else {
                    row.coerceIn(0, rows - 1)
                }
                cursorX = col.coerceIn(0, cols - 1)
                pendingWrap = false
            }
            'd' -> {
                val row = param(params, 0, 1) - 1
                cursorY = if (originMode) {
                    (scrollTop + row).coerceIn(scrollTop, scrollBottom)
                } else {
                    row.coerceIn(0, rows - 1)
                }
                pendingWrap = false
            }
            'I' -> {
                repeat(param(params, 0, 1)) {
                    cursorX = minOf(((cursorX / 8) + 1) * 8, cols - 1)
                }
                pendingWrap = false
            }
            'Z' -> {
                repeat(param(params, 0, 1)) {
                    cursorX = if (cursorX == 0) 0 else ((cursorX - 1) / 8) * 8
                }
                pendingWrap = false
            }
            'J' -> eraseDisplay(params.getOrNull(0)?.firstOrNull() ?: 0)
            'K' -> eraseLine(params.getOrNull(0)?.firstOrNull() ?: 0)
            'L' -> insertLines(param(params, 0, 1))
            'M' -> deleteLines(param(params, 0, 1))
            'P' -> deleteChars(param(params, 0, 1))
            '@' -> insertChars(param(params, 0, 1))
            'X' -> eraseChars(param(params, 0, 1))
            'S' -> scrollUpRegion(scrollTop, scrollBottom, param(params, 0, 1), true)
            'T' -> scrollDownRegion(scrollTop, scrollBottom, param(params, 0, 1))
            'b' -> {
                if (lastPrintedText.isNotEmpty()) {
                    repeat(param(params, 0, 1)) {
                        lastPrintedText.codePoints().forEach { printCodepoint(it) }
                    }
                }
            }
            'm' -> applySgr(params)
            'r' -> {
                val top = param(params, 0, 1) - 1
                val bottom = param(params, 1, rows) - 1
                if (top in 0 until rows && bottom in 0 until rows && top < bottom) {
                    scrollTop = top
                    scrollBottom = bottom
                } else if (params.isEmpty()) {
                    scrollTop = 0
                    scrollBottom = rows - 1
                }
                cursorX = 0
                cursorY = if (originMode) scrollTop else 0
                pendingWrap = false
            }
            's' -> if (!private) saveCursor()
            'h' -> setModes(params, private, true)
            'l' -> setModes(params, private, false)
            'c' -> onResponse?.invoke("\u001B[?62;22c")
            'n' -> {
                when (params.getOrNull(0)?.firstOrNull() ?: 0) {
                    5 -> onResponse?.invoke("\u001B[0n")
                    6 -> onResponse?.invoke("\u001B[${cursorY + 1};${cursorX + 1}R")
                }
            }
            't' -> {
                when (params.getOrNull(0)?.firstOrNull() ?: 0) {
                    18 -> onResponse?.invoke("\u001B[8;$rows;${cols}t")
                    19 -> onResponse?.invoke("\u001B[9;$rows;${cols}t")
                }
            }
            'u' -> {
                if (private) {
                    onResponse?.invoke("\u001B[?0u")
                } else {
                    restoreCursor()
                }
            }
            else -> Unit
        }
    }

    private fun scrollTopLimit(): Int = if (cursorY in scrollTop..scrollBottom) scrollTop else 0

    private fun scrollBottomLimit(): Int =
        if (cursorY in scrollTop..scrollBottom) scrollBottom else rows - 1

    private fun setModes(params: List<List<Int>>, private: Boolean, enabled: Boolean) {
        for (group in params) {
            when (group.firstOrNull() ?: 0) {
                1 -> if (private) appCursorKeys = enabled
                4 -> if (!private) insertMode = enabled
                6 -> if (private) {
                    originMode = enabled
                    cursorX = 0
                    cursorY = if (enabled) scrollTop else 0
                }
                7 -> if (private) autoWrap = enabled
                20 -> if (!private) newlineMode = enabled
                25 -> if (private) cursorVisible = enabled
                47, 1047 -> if (private) switchAlt(enabled, clear = false, save = false)
                1048 -> if (private) {
                    if (enabled) saveCursor() else restoreCursor()
                }
                1049 -> if (private) switchAlt(enabled, clear = true, save = true)
                2004 -> if (private) bracketedPaste = enabled
                else -> Unit
            }
        }
    }

    private fun switchAlt(enabled: Boolean, clear: Boolean, save: Boolean) {
        if (enabled && !usingAlt) {
            if (save) savedMain = captureCursor()
            usingAlt = true
            if (clear) altGrid = blankGrid(cols, rows)
            cursorX = 0
            cursorY = 0
            scrollTop = 0
            scrollBottom = rows - 1
            pendingWrap = false
        } else if (!enabled && usingAlt) {
            usingAlt = false
            scrollTop = 0
            scrollBottom = rows - 1
            pendingWrap = false
            if (save && savedMain != null) {
                applySaved(savedMain!!)
            }
        }
    }

    private fun captureCursor(): SavedCursor = SavedCursor(
        cursorX, cursorY, curFg, curBg, curFlags,
        charsetG0, charsetG1, activeCharset, pendingWrap, originMode
    )

    private fun applySaved(saved: SavedCursor) {
        cursorX = saved.x.coerceIn(0, cols - 1)
        cursorY = saved.y.coerceIn(0, rows - 1)
        curFg = saved.fg
        curBg = saved.bg
        curFlags = saved.flags
        charsetG0 = saved.charsetG0
        charsetG1 = saved.charsetG1
        activeCharset = saved.activeCharset
        pendingWrap = saved.pendingWrap
        originMode = saved.originMode
    }

    private fun saveCursor() {
        if (usingAlt) savedAlt = captureCursor() else savedMain = captureCursor()
    }

    private fun restoreCursor() {
        val saved = if (usingAlt) savedAlt else savedMain
        if (saved != null) applySaved(saved)
    }

    private fun resetAll() {
        mainGrid = blankGrid(cols, rows)
        altGrid = blankGrid(cols, rows)
        usingAlt = false
        scrollback.clear()
        cursorX = 0
        cursorY = 0
        scrollTop = 0
        scrollBottom = rows - 1
        curFg = DEFAULT_FG
        curBg = DEFAULT_BG
        curFlags = 0
        pendingWrap = false
        insertMode = false
        originMode = false
        autoWrap = true
        newlineMode = false
        cursorVisible = true
        appCursorKeys = false
        bracketedPaste = false
        charsetG0 = 'B'
        charsetG1 = 'B'
        activeCharset = 0
    }

    private fun indexDown() {
        if (cursorY == scrollBottom) {
            scrollUpRegion(scrollTop, scrollBottom, 1, true)
        } else if (cursorY < rows - 1) {
            cursorY++
        }
    }

    private fun reverseIndex() {
        if (cursorY == scrollTop) {
            scrollDownRegion(scrollTop, scrollBottom, 1)
        } else if (cursorY > 0) {
            cursorY--
        }
    }

    private fun scrollUpRegion(top: Int, bottom: Int, count: Int, saveScrollback: Boolean) {
        val screen = grid()
        val lines = count.coerceIn(1, bottom - top + 1)
        repeat(lines) {
            if (saveScrollback && !usingAlt && top == 0) {
                scrollback.addLast(screen[top].map { it.copy() }.toTypedArray())
                while (scrollback.size > MAX_SCROLLBACK) scrollback.removeFirst()
            }
            for (y in top until bottom) {
                screen[y] = screen[y + 1]
            }
            screen[bottom] = Array(cols) { erasedCell() }
        }
    }

    private fun scrollDownRegion(top: Int, bottom: Int, count: Int) {
        val screen = grid()
        val lines = count.coerceIn(1, bottom - top + 1)
        repeat(lines) {
            for (y in bottom downTo top + 1) {
                screen[y] = screen[y - 1]
            }
            screen[top] = Array(cols) { erasedCell() }
        }
    }

    private fun insertLines(count: Int) {
        if (cursorY !in scrollTop..scrollBottom) return
        scrollDownRegion(cursorY, scrollBottom, count)
    }

    private fun deleteLines(count: Int) {
        if (cursorY !in scrollTop..scrollBottom) return
        scrollUpRegion(cursorY, scrollBottom, count, false)
    }

    private fun insertChars(count: Int) {
        val line = grid()[cursorY]
        val shift = count.coerceIn(1, cols - cursorX)
        for (x in cols - 1 downTo cursorX + shift) {
            line[x] = line[x - shift]
        }
        for (x in cursorX until cursorX + shift) {
            line[x] = erasedCell()
        }
    }

    private fun deleteChars(count: Int) {
        val line = grid()[cursorY]
        val shift = count.coerceIn(1, cols - cursorX)
        for (x in cursorX until cols - shift) {
            line[x] = line[x + shift]
        }
        for (x in cols - shift until cols) {
            line[x] = erasedCell()
        }
    }

    private fun eraseChars(count: Int) {
        val line = grid()[cursorY]
        val end = minOf(cols, cursorX + count.coerceAtLeast(1))
        for (x in cursorX until end) {
            line[x] = erasedCell()
        }
    }

    private fun eraseLine(mode: Int) {
        val line = grid()[cursorY]
        val range = when (mode) {
            1 -> 0..cursorX
            2 -> 0 until cols
            else -> cursorX until cols
        }
        for (x in range) line[x] = erasedCell()
    }

    private fun eraseDisplay(mode: Int) {
        val screen = grid()
        when (mode) {
            1 -> {
                for (y in 0 until cursorY) {
                    for (x in 0 until cols) screen[y][x] = erasedCell()
                }
                eraseLine(1)
            }
            2, 3 -> {
                for (y in 0 until rows) {
                    for (x in 0 until cols) screen[y][x] = erasedCell()
                }
                if (mode == 3) scrollback.clear()
            }
            else -> {
                eraseLine(0)
                for (y in cursorY + 1 until rows) {
                    for (x in 0 until cols) screen[y][x] = erasedCell()
                }
            }
        }
    }

    private fun applySgr(params: List<List<Int>>) {
        if (params.isEmpty()) {
            resetAttrs()
            return
        }
        var i = 0
        while (i < params.size) {
            val group = params[i]
            val code = group.firstOrNull() ?: 0
            when (code) {
                0 -> resetAttrs()
                1 -> curFlags = curFlags or FLAG_BOLD
                2 -> curFlags = curFlags or FLAG_DIM
                3 -> curFlags = curFlags or FLAG_ITALIC
                4 -> curFlags = curFlags or FLAG_UNDERLINE
                5 -> curFlags = curFlags or FLAG_BLINK
                7 -> curFlags = curFlags or FLAG_REVERSE
                9 -> curFlags = curFlags or FLAG_STRIKE
                21, 22 -> curFlags = curFlags and (FLAG_BOLD or FLAG_DIM).inv()
                23 -> curFlags = curFlags and FLAG_ITALIC.inv()
                24 -> curFlags = curFlags and FLAG_UNDERLINE.inv()
                25 -> curFlags = curFlags and FLAG_BLINK.inv()
                27 -> curFlags = curFlags and FLAG_REVERSE.inv()
                29 -> curFlags = curFlags and FLAG_STRIKE.inv()
                in 30..37 -> curFg = palette(code - 30)
                38 -> {
                    val parsed = parseExtendedColor(params, i, group)
                    if (parsed != null) {
                        curFg = parsed.first
                        i = parsed.second
                    }
                }
                39 -> curFg = DEFAULT_FG
                in 40..47 -> curBg = palette(code - 40)
                48 -> {
                    val parsed = parseExtendedColor(params, i, group)
                    if (parsed != null) {
                        curBg = parsed.first
                        i = parsed.second
                    }
                }
                49 -> curBg = DEFAULT_BG
                in 90..97 -> curFg = palette(code - 90 + 8)
                in 100..107 -> curBg = palette(code - 100 + 8)
                else -> Unit
            }
            i++
        }
    }

    private fun resetAttrs() {
        curFg = DEFAULT_FG
        curBg = DEFAULT_BG
        curFlags = 0
    }

    private fun parseExtendedColor(
        params: List<List<Int>>,
        index: Int,
        group: List<Int>
    ): Pair<Int, Int>? {
        if (group.size > 1) {
            return when (group[1]) {
                5 -> group.getOrNull(2)?.let { palette(it) to index }
                2 -> {
                    val offset = if (group.size >= 6) 3 else 2
                    val r = group.getOrNull(offset) ?: return null
                    val g = group.getOrNull(offset + 1) ?: return null
                    val b = group.getOrNull(offset + 2) ?: return null
                    rgb(r, g, b) to index
                }
                else -> null
            }
        }
        val mode = params.getOrNull(index + 1)?.firstOrNull() ?: return null
        return when (mode) {
            5 -> params.getOrNull(index + 2)?.firstOrNull()?.let { palette(it) to index + 2 }
            2 -> {
                val r = params.getOrNull(index + 2)?.firstOrNull() ?: return null
                val g = params.getOrNull(index + 3)?.firstOrNull() ?: return null
                val b = params.getOrNull(index + 4)?.firstOrNull() ?: return null
                rgb(r, g, b) to index + 4
            }
            else -> null
        }
    }

    private fun printCodepoint(codepoint: Int) {
        val charset = if (activeCharset == 0) charsetG0 else charsetG1
        val mapped = if (charset == '0') mapLineDrawing(codepoint) else codepoint
        val width = charWidth(mapped)
        if (width == 0) {
            if (lastPrintX >= 0 && lastPrintY in 0 until rows) {
                val cell = grid()[lastPrintY].getOrNull(lastPrintX)
                if (cell != null && cell.width > 0) {
                    cell.text += String(Character.toChars(mapped))
                }
            }
            return
        }
        if (pendingWrap) {
            if (autoWrap) {
                cursorX = 0
                indexDown()
            }
            pendingWrap = false
        }
        if (width == 2 && cursorX >= cols - 1) {
            if (autoWrap) {
                cursorX = 0
                indexDown()
            } else {
                return
            }
        }
        if (insertMode) insertChars(width)
        val text = String(Character.toChars(mapped))
        val line = grid()[cursorY]
        clearWideAt(cursorX, cursorY)
        if (width == 2) clearWideAt(cursorX + 1, cursorY)
        line[cursorX] = TermCell(text, curFg, curBg, curFlags, width)
        if (width == 2 && cursorX + 1 < cols) {
            line[cursorX + 1] = TermCell("", curFg, curBg, curFlags, 0)
        }
        lastPrintX = cursorX
        lastPrintY = cursorY
        lastPrintedText = text
        if (cursorX + width >= cols) {
            cursorX = cols - 1
            pendingWrap = autoWrap
        } else {
            cursorX += width
        }
    }

    private fun clearWideAt(x: Int, y: Int) {
        if (x !in 0 until cols || y !in 0 until rows) return
        val line = grid()[y]
        val cell = line[x]
        if (cell.width == 0 && x > 0) {
            line[x - 1] = erasedCell()
        } else if (cell.width == 2 && x + 1 < cols) {
            line[x + 1] = erasedCell()
        }
    }

    private fun mapLineDrawing(codepoint: Int): Int {
        return when (codepoint) {
            0x5F -> 0x00A0
            0x60 -> 0x25C6
            0x61 -> 0x2592
            0x62 -> 0x2409
            0x63 -> 0x240C
            0x64 -> 0x240D
            0x65 -> 0x240A
            0x66 -> 0x00B0
            0x67 -> 0x00B1
            0x68 -> 0x2424
            0x69 -> 0x240B
            0x6A -> 0x2518
            0x6B -> 0x2510
            0x6C -> 0x250C
            0x6D -> 0x2514
            0x6E -> 0x253C
            0x6F -> 0x23BA
            0x70 -> 0x23BB
            0x71 -> 0x2500
            0x72 -> 0x23BC
            0x73 -> 0x23BD
            0x74 -> 0x251C
            0x75 -> 0x2524
            0x76 -> 0x2534
            0x77 -> 0x252C
            0x78 -> 0x2502
            0x79 -> 0x2264
            0x7A -> 0x2265
            0x7B -> 0x03C0
            0x7C -> 0x2260
            0x7D -> 0x00A3
            0x7E -> 0x00B7
            else -> codepoint
        }
    }

    companion object {
        const val FLAG_BOLD = 1
        const val FLAG_DIM = 2
        const val FLAG_ITALIC = 4
        const val FLAG_UNDERLINE = 8
        const val FLAG_BLINK = 16
        const val FLAG_REVERSE = 32
        const val FLAG_STRIKE = 64
        const val DEFAULT_FG = 0xFFE6EDF3.toInt()
        const val DEFAULT_BG = 0xFF0B0F14.toInt()
        const val MAX_SCROLLBACK = 2000

        private const val STATE_GROUND = 0
        private const val STATE_ESC = 1
        private const val STATE_CSI = 2
        private const val STATE_OSC = 3
        private const val STATE_OSC_ESC = 4
        private const val STATE_STRING = 5
        private const val STATE_STRING_ESC = 6
        private const val STATE_CHARSET = 7

        private fun blankGrid(cols: Int, rows: Int): Array<Array<TermCell>> {
            return Array(rows) { Array(cols) { TermCell() } }
        }

        fun rgb(r: Int, g: Int, b: Int): Int {
            return (0xFF shl 24) or
                (r.coerceIn(0, 255) shl 16) or
                (g.coerceIn(0, 255) shl 8) or
                b.coerceIn(0, 255)
        }

        fun palette(index: Int): Int {
            val base = intArrayOf(
                0xFF000000.toInt(), 0xFFCD3131.toInt(), 0xFF0DBC79.toInt(), 0xFFE5E510.toInt(),
                0xFF2472C8.toInt(), 0xFFBC3FBC.toInt(), 0xFF11A8CD.toInt(), 0xFFE5E5E5.toInt(),
                0xFF666666.toInt(), 0xFFF14C4C.toInt(), 0xFF23D18B.toInt(), 0xFFF5F543.toInt(),
                0xFF3B8EEA.toInt(), 0xFFD670D6.toInt(), 0xFF29B8DB.toInt(), 0xFFFFFFFF.toInt()
            )
            val i = index.coerceIn(0, 255)
            if (i < 16) return base[i]
            if (i >= 232) {
                val value = 8 + (i - 232) * 10
                return rgb(value, value, value)
            }
            val n = i - 16
            val steps = intArrayOf(0, 95, 135, 175, 215, 255)
            return rgb(steps[n / 36], steps[(n / 6) % 6], steps[n % 6])
        }

        fun charWidth(codepoint: Int): Int {
            if (codepoint == 0) return 0
            if (codepoint in 0x0300..0x036F || codepoint in 0x0483..0x0489 ||
                codepoint in 0x0591..0x05BD || codepoint in 0x0610..0x061A ||
                codepoint in 0x064B..0x065F || codepoint == 0x0670 ||
                codepoint in 0x06D6..0x06DC || codepoint in 0x0E31..0x0E3A ||
                codepoint in 0x0E47..0x0E4E || codepoint in 0x1AB0..0x1AFF ||
                codepoint in 0x1DC0..0x1DFF || codepoint in 0x20D0..0x20FF ||
                codepoint in 0xFE00..0xFE0F || codepoint in 0xFE20..0xFE2F ||
                codepoint == 0x200B || codepoint == 0x200D || codepoint == 0xFEFF
            ) return 0
            if (codepoint in 0x1100..0x115F || codepoint in 0x2329..0x232A ||
                codepoint in 0x2E80..0x303E || codepoint in 0x3040..0xA4CF ||
                codepoint in 0xAC00..0xD7A3 || codepoint in 0xF900..0xFAFF ||
                codepoint in 0xFE10..0xFE19 || codepoint in 0xFE30..0xFE6F ||
                codepoint in 0xFF00..0xFF60 || codepoint in 0xFFE0..0xFFE6 ||
                codepoint in 0x1F300..0x1F64F || codepoint in 0x1F900..0x1F9FF ||
                codepoint in 0x1F680..0x1F6FF || codepoint in 0x2600..0x26FF ||
                codepoint in 0x2700..0x27BF || codepoint in 0x20000..0x2FFFD ||
                codepoint in 0x30000..0x3FFFD
            ) return 2
            return 1
        }
    }
}
