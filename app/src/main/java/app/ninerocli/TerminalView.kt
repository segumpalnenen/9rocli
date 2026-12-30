package app.ninerocli

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.coroutines.delay

@Composable
fun ClaudeTerminalView(session: PtySession, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var scrollOffset by remember(session.key) { mutableStateOf(0) }
    var ctrlArmed by remember(session.key) { mutableStateOf(false) }
    var blinkOn by remember { mutableStateOf(true) }
    var field by remember(session.key) {
        mutableStateOf(TextFieldValue(" ", TextRange(1)))
    }
    val version = session.version
    val snapshot = remember(version, scrollOffset) {
        session.emulator.snapshot(scrollOffset)
    }
    val fontSizePx = with(density) { 12.sp.toPx() }
    val measurePaint = remember(fontSizePx) {
        Paint().apply {
            typeface = Typeface.MONOSPACE
            textSize = fontSizePx
            isAntiAlias = true
        }
    }
    val cellWidth = remember(fontSizePx) { measurePaint.measureText("M") }
    val cellHeight = fontSizePx * 1.28f
    val typefaces = remember {
        mapOf(
            0 to Typeface.MONOSPACE,
            Typeface.BOLD to Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            Typeface.ITALIC to Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC),
            (Typeface.BOLD or Typeface.ITALIC) to
                Typeface.create(Typeface.MONOSPACE, Typeface.BOLD or Typeface.ITALIC)
        )
    }
    val drawPaint = remember(fontSizePx) {
        Paint().apply {
            textSize = fontSizePx
            isAntiAlias = true
        }
    }

    LaunchedEffect(session.key) {
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {
        }
        keyboard?.show()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(530)
            blinkOn = !blinkOn
        }
    }

    fun sendRaw(text: String) {
        scrollOffset = 0
        session.writeText(text)
    }

    fun sendInserted(text: String) {
        if (text.isEmpty()) return
        val normalized = text.replace("\r\n", "\r").replace("\n", "\r")
        if (ctrlArmed && normalized.length == 1) {
            ctrlArmed = false
            val code = controlCode(normalized[0])
            if (code != null) {
                sendRaw(code.toChar().toString())
                return
            }
        }
        sendRaw(normalized)
    }

    fun arrowSequence(letter: Char): String {
        return when {
            ctrlArmed -> {
                ctrlArmed = false
                "\u001B[1;5$letter"
            }
            session.emulator.appCursorKeys -> "\u001BO$letter"
            else -> "\u001B[$letter"
        }
    }

    fun pasteClipboard() {
        val text = clipboard.getText()?.text ?: return
        if (text.isEmpty()) return
        val normalized = text.replace("\r\n", "\r")
        if (session.emulator.bracketedPaste) {
            sendRaw("\u001B[200~" + normalized + "\u001B[201~")
        } else {
            sendRaw(normalized.replace("\n", "\r"))
        }
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(TerminalEmulator.DEFAULT_BG))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .onSizeChanged { size ->
                        val cols = (size.width / cellWidth).toInt().coerceIn(10, 300)
                        val rows = (size.height / cellHeight).toInt().coerceIn(3, 200)
                        session.resize(cols, rows)
                    }
                    .pointerInput(session.key) {
                        detectTapGestures {
                            try {
                                focusRequester.requestFocus()
                            } catch (_: Exception) {
                            }
                            keyboard?.show()
                        }
                    }
                    .pointerInput(session.key, cellHeight) {
                        var accumulated = 0f
                        detectVerticalDragGestures(
                            onDragEnd = { accumulated = 0f },
                            onDragCancel = { accumulated = 0f }
                        ) { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount
                            val lines = (accumulated / cellHeight).toInt()
                            if (lines != 0) {
                                accumulated -= lines * cellHeight
                                scrollOffset = (scrollOffset + lines)
                                    .coerceIn(0, snapshot.scrollbackSize)
                            }
                        }
                    }
            ) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val baselineOffset = -drawPaint.fontMetrics.ascent
                    snapshot.lines.forEachIndexed { row, line ->
                        var x = 0
                        val top = row * cellHeight
                        while (x < line.size) {
                            val cell = line[x]
                            if (cell.width == 0) {
                                x++
                                continue
                            }
                            val reverse = cell.flags and TerminalEmulator.FLAG_REVERSE != 0
                            val bg = if (reverse) cell.fg else cell.bg
                            val fg = if (reverse) cell.bg else cell.fg
                            val cellPixelWidth = cellWidth * maxOf(1, cell.width)
                            if (bg != TerminalEmulator.DEFAULT_BG) {
                                drawPaint.color = bg
                                drawPaint.style = Paint.Style.FILL
                                native.drawRect(
                                    x * cellWidth,
                                    top,
                                    x * cellWidth + cellPixelWidth,
                                    top + cellHeight,
                                    drawPaint
                                )
                            }
                            if (cell.text.isNotEmpty() && cell.text != " ") {
                                var style = 0
                                if (cell.flags and TerminalEmulator.FLAG_BOLD != 0) {
                                    style = style or Typeface.BOLD
                                }
                                if (cell.flags and TerminalEmulator.FLAG_ITALIC != 0) {
                                    style = style or Typeface.ITALIC
                                }
                                drawPaint.typeface = typefaces[style] ?: Typeface.MONOSPACE
                                drawPaint.color = fg
                                if (cell.flags and TerminalEmulator.FLAG_DIM != 0) {
                                    drawPaint.alpha = 150
                                } else {
                                    drawPaint.alpha = 255
                                }
                                drawPaint.isUnderlineText =
                                    cell.flags and TerminalEmulator.FLAG_UNDERLINE != 0
                                drawPaint.isStrikeThruText =
                                    cell.flags and TerminalEmulator.FLAG_STRIKE != 0
                                native.drawText(
                                    cell.text,
                                    x * cellWidth,
                                    top + baselineOffset,
                                    drawPaint
                                )
                                drawPaint.alpha = 255
                                drawPaint.isUnderlineText = false
                                drawPaint.isStrikeThruText = false
                            }
                            x += maxOf(1, cell.width)
                        }
                    }
                    if (snapshot.cursorVisible && blinkOn) {
                        val cx = snapshot.cursorX
                        val cy = snapshot.cursorY
                        drawRect(
                            color = Color(TerminalEmulator.DEFAULT_FG).copy(alpha = 0.85f),
                            topLeft = Offset(cx * cellWidth, cy * cellHeight),
                            size = Size(cellWidth, cellHeight)
                        )
                        val under = snapshot.lines.getOrNull(cy)?.getOrNull(cx)
                        if (under != null && under.text.isNotEmpty() && under.text != " ") {
                            drawPaint.typeface = Typeface.MONOSPACE
                            drawPaint.color = TerminalEmulator.DEFAULT_BG
                            drawPaint.alpha = 255
                            native.drawText(
                                under.text,
                                cx * cellWidth,
                                cy * cellHeight + baselineOffset,
                                drawPaint
                            )
                        }
                    }
                }
            }
            BasicTextField(
                value = field,
                onValueChange = { newValue ->
                    if (newValue.composition != null) {
                        field = newValue
                    } else {
                        val oldText = field.text
                        val newText = newValue.text
                        when {
                            newText == oldText -> Unit
                            newText.length < oldText.length && oldText.startsWith(newText) -> {
                                repeat(oldText.length - newText.length) {
                                    sendRaw("\u007F")
                                }
                            }
                            newText.startsWith(oldText) -> {
                                sendInserted(newText.drop(oldText.length))
                            }
                            else -> {
                                var prefix = 0
                                while (prefix < minOf(oldText.length, newText.length) &&
                                    oldText[prefix] == newText[prefix]
                                ) {
                                    prefix++
                                }
                                repeat(oldText.length - prefix) {
                                    sendRaw("\u007F")
                                }
                                sendInserted(newText.drop(prefix))
                            }
                        }
                        field = TextFieldValue(" ", TextRange(1))
                    }
                },
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0f)
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            handleTerminalKey(
                                event.nativeKeyEvent,
                                session.emulator.appCursorKeys,
                                ctrlArmed,
                                onCtrlConsumed = { ctrlArmed = false },
                                send = { sendRaw(it) }
                            )
                        }
                    },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.None
                ),
                singleLine = false
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TermKey("Esc") { sendRaw("\u001B") }
            TermKey("Tab") { sendRaw("\t") }
            TermKey("Ctrl", active = ctrlArmed) { ctrlArmed = !ctrlArmed }
            TermKey("←") { sendRaw(arrowSequence('D')) }
            TermKey("↑") { sendRaw(arrowSequence('A')) }
            TermKey("↓") { sendRaw(arrowSequence('B')) }
            TermKey("→") { sendRaw(arrowSequence('C')) }
            TermKey("Enter") { sendRaw("\r") }
            TermKey("^C") { sendRaw("\u0003") }
            TermKey("Tempel") { pasteClipboard() }
        }
    }
}

@Composable
private fun TermKey(label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .focusProperties { canFocus = false }
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (active) Color.White.copy(alpha = 0.92f)
                else Color.White.copy(alpha = 0.10f)
            )
            .border(
                1.dp,
                Color.White.copy(alpha = if (active) 0.9f else 0.28f),
                RoundedCornerShape(999.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            color = if (active) Color(0xFF0B1220) else InkText,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
        )
    }
}

fun controlCode(char: Char): Int? {
    return when {
        char in 'a'..'z' -> char - 'a' + 1
        char in 'A'..'Z' -> char - 'A' + 1
        char == ' ' -> 0
        char == '[' -> 27
        char == '\\' -> 28
        char == ']' -> 29
        char == '^' -> 30
        char == '_' -> 31
        char == '?' -> 127
        else -> null
    }
}

private fun handleTerminalKey(
    event: android.view.KeyEvent,
    appCursorKeys: Boolean,
    ctrlArmed: Boolean,
    onCtrlConsumed: () -> Unit,
    send: (String) -> Unit
): Boolean {
    val ctrl = ctrlArmed ||
        event.isCtrlPressed ||
        event.metaState and android.view.KeyEvent.META_CTRL_MASK != 0
    val alt = event.isAltPressed ||
        event.metaState and android.view.KeyEvent.META_ALT_MASK != 0
    val shift = event.isShiftPressed
    fun arrow(letter: Char): String {
        return when {
            ctrl -> "\u001B[1;5$letter"
            alt -> "\u001B[1;3$letter"
            shift -> "\u001B[1;2$letter"
            appCursorKeys -> "\u001BO$letter"
            else -> "\u001B[$letter"
        }
    }
    val sequence: String? = when (event.keyCode) {
        android.view.KeyEvent.KEYCODE_ENTER,
        android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> "\r"
        android.view.KeyEvent.KEYCODE_DEL -> if (alt) "\u001B\u007F" else "\u007F"
        android.view.KeyEvent.KEYCODE_FORWARD_DEL -> "\u001B[3~"
        android.view.KeyEvent.KEYCODE_TAB -> if (shift) "\u001B[Z" else "\t"
        android.view.KeyEvent.KEYCODE_ESCAPE -> "\u001B"
        android.view.KeyEvent.KEYCODE_DPAD_UP -> arrow('A')
        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> arrow('B')
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> arrow('C')
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> arrow('D')
        android.view.KeyEvent.KEYCODE_MOVE_HOME ->
            if (appCursorKeys) "\u001BOH" else "\u001B[H"
        android.view.KeyEvent.KEYCODE_MOVE_END ->
            if (appCursorKeys) "\u001BOF" else "\u001B[F"
        android.view.KeyEvent.KEYCODE_PAGE_UP -> "\u001B[5~"
        android.view.KeyEvent.KEYCODE_PAGE_DOWN -> "\u001B[6~"
        android.view.KeyEvent.KEYCODE_INSERT -> "\u001B[2~"
        android.view.KeyEvent.KEYCODE_F1 -> "\u001BOP"
        android.view.KeyEvent.KEYCODE_F2 -> "\u001BOQ"
        android.view.KeyEvent.KEYCODE_F3 -> "\u001BOR"
        android.view.KeyEvent.KEYCODE_F4 -> "\u001BOS"
        android.view.KeyEvent.KEYCODE_F5 -> "\u001B[15~"
        android.view.KeyEvent.KEYCODE_F6 -> "\u001B[17~"
        android.view.KeyEvent.KEYCODE_F7 -> "\u001B[18~"
        android.view.KeyEvent.KEYCODE_F8 -> "\u001B[19~"
        android.view.KeyEvent.KEYCODE_F9 -> "\u001B[20~"
        android.view.KeyEvent.KEYCODE_F10 -> "\u001B[21~"
        android.view.KeyEvent.KEYCODE_F11 -> "\u001B[23~"
        android.view.KeyEvent.KEYCODE_F12 -> "\u001B[24~"
        else -> null
    }
    if (sequence != null) {
        if (ctrlArmed) onCtrlConsumed()
        send(sequence)
        return true
    }
    val unicode = event.unicodeChar
    if (unicode != 0) {
        val char = unicode.toChar()
        if (ctrl) {
            val code = controlCode(char)
            if (code != null) {
                if (ctrlArmed) onCtrlConsumed()
                send(code.toChar().toString())
                return true
            }
            return false
        }
        if (alt) {
            send("\u001B" + char)
            return true
        }
        return false
    }
    return false
}
