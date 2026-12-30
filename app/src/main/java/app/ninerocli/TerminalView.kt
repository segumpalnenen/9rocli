package app.ninerocli

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

@Composable
fun ClaudeTerminalView(session: PtySession, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val inputMethodManager = remember(context) {
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    }
    var inputView by remember(session.key) { mutableStateOf<EditText?>(null) }
    val inputViewRef = rememberUpdatedState(inputView)
    val inputState = remember(session.key) { TerminalInputState() }
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    var scrollOffset by remember(session.key) { mutableStateOf(0) }
    var ctrlArmed by remember(session.key) { mutableStateOf(false) }
    var blinkOn by remember { mutableStateOf(true) }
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
        delay(300)
        showKeyboard(inputViewRef.value, inputMethodManager, "terminal dibuka")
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

    val sendRawRef = rememberUpdatedState { text: String -> sendRaw(text) }
    val sendInsertedRef = rememberUpdatedState { text: String -> sendInserted(text) }
    val ctrlArmedRef = rememberUpdatedState(ctrlArmed)
    val appCursorKeysRef = rememberUpdatedState(session.emulator.appCursorKeys)
    val clearCtrlRef = rememberUpdatedState { ctrlArmed = false }

    fun refocusAfterSpecialKey() {
        val view = inputView ?: return
        view.requestFocus()
        if (imeVisible) {
            inputMethodManager.showSoftInput(view, InputMethodManager.SHOW_FORCED)
        }
    }

    fun toggleKeyboard() {
        val view = inputView
        if (view == null) {
            LogStore.append("[keyboard] tombol Keyboard ditekan, EditText belum terpasang")
            return
        }
        if (imeVisible) {
            val hidden = inputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)
            LogStore.append("[keyboard] sembunyikan keyboard, hasil=$hidden")
        } else {
            showKeyboard(view, inputMethodManager, "tombol Keyboard")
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
                .pointerInput(session.key) {
                    detectTapGestures {
                        showKeyboard(inputViewRef.value, inputMethodManager, "tap terminal")
                    }
                }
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
            AndroidView(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(1.dp),
                factory = { factoryContext ->
                    EditText(factoryContext).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
                        visibility = android.view.View.VISIBLE
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setSingleLine(false)
                        maxLines = 1
                        setHorizontallyScrolling(true)
                        inputType = InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                            EditorInfo.IME_FLAG_NO_FULLSCREEN or
                            EditorInfo.IME_ACTION_NONE
                        setTextColor(AndroidColor.TRANSPARENT)
                        setHintTextColor(AndroidColor.TRANSPARENT)
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        setCursorVisible(false)
                        textSize = 1f
                        gravity = Gravity.TOP or Gravity.START
                        setPadding(0, 0, 0, 0)
                        setText(TERMINAL_INPUT_SENTINEL)
                        setSelection(TERMINAL_INPUT_SENTINEL.length)
                        setOnFocusChangeListener { _, hasFocus ->
                            LogStore.append("[keyboard] fokus EditText berubah, fokus=$hasFocus")
                        }
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(
                                text: CharSequence?,
                                start: Int,
                                count: Int,
                                after: Int
                            ) {
                            }

                            override fun onTextChanged(
                                text: CharSequence?,
                                start: Int,
                                before: Int,
                                count: Int
                            ) {
                            }

                            override fun afterTextChanged(editable: Editable?) {
                                if (editable == null || inputState.resetting) return
                                val composingStart =
                                    BaseInputConnection.getComposingSpanStart(editable)
                                val composingEnd =
                                    BaseInputConnection.getComposingSpanEnd(editable)
                                if (composingStart >= 0 && composingEnd > composingStart) {
                                    inputState.composing = true
                                    return
                                }
                                val newText = editable.toString()
                                val diff = terminalInputDiff(inputState.text, newText)
                                repeat(diff.deletions) {
                                    sendRawRef.value("\u007F")
                                }
                                if (diff.inserted.isNotEmpty()) {
                                    sendInsertedRef.value(diff.inserted)
                                }
                                inputState.composing = false
                                inputState.text = TERMINAL_INPUT_SENTINEL
                                inputState.resetting = true
                                try {
                                    editable.replace(
                                        0,
                                        editable.length,
                                        TERMINAL_INPUT_SENTINEL
                                    )
                                    setSelection(TERMINAL_INPUT_SENTINEL.length)
                                } finally {
                                    inputState.resetting = false
                                }
                            }
                        })
                        setOnKeyListener { _, _, event ->
                            if (event.action != android.view.KeyEvent.ACTION_DOWN) {
                                false
                            } else {
                                handleTerminalKey(
                                    event,
                                    appCursorKeysRef.value,
                                    ctrlArmedRef.value,
                                    onCtrlConsumed = { clearCtrlRef.value() },
                                    send = { sendRawRef.value(it) }
                                )
                            }
                        }
                        inputView = this
                    }
                },
                update = { view ->
                    if (inputView !== view) inputView = view
                }
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TermKey("Keyboard", active = imeVisible) { toggleKeyboard() }
            TermKey("Esc") { sendRaw("\u001B"); refocusAfterSpecialKey() }
            TermKey("Tab") { sendRaw("\t"); refocusAfterSpecialKey() }
            TermKey("Ctrl", active = ctrlArmed) {
                ctrlArmed = !ctrlArmed
                refocusAfterSpecialKey()
            }
            TermKey("←") { sendRaw(arrowSequence('D')); refocusAfterSpecialKey() }
            TermKey("↑") { sendRaw(arrowSequence('A')); refocusAfterSpecialKey() }
            TermKey("↓") { sendRaw(arrowSequence('B')); refocusAfterSpecialKey() }
            TermKey("→") { sendRaw(arrowSequence('C')); refocusAfterSpecialKey() }
            TermKey("Enter") { sendRaw("\r"); refocusAfterSpecialKey() }
            TermKey("^C") { sendRaw("\u0003"); refocusAfterSpecialKey() }
            TermKey("Tempel") { pasteClipboard(); refocusAfterSpecialKey() }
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

const val TERMINAL_INPUT_SENTINEL = " "

class TerminalInputState {
    var text: String = TERMINAL_INPUT_SENTINEL
    var composing: Boolean = false
    var resetting: Boolean = false
}

data class TerminalInputDiff(val deletions: Int, val inserted: String)

fun terminalInputDiff(oldText: String, newText: String): TerminalInputDiff {
    if (newText == oldText) return TerminalInputDiff(0, "")
    var prefix = 0
    while (prefix < minOf(oldText.length, newText.length) &&
        oldText[prefix] == newText[prefix]
    ) {
        prefix++
    }
    return TerminalInputDiff(
        deletions = oldText.length - prefix,
        inserted = newText.drop(prefix)
    )
}

fun showKeyboard(view: EditText?, manager: InputMethodManager, reason: String) {
    if (view == null) {
        LogStore.append("[keyboard] tampilkan keyboard ($reason), EditText belum terpasang")
        return
    }
    val focused = view.requestFocus()
    val shown = manager.showSoftInput(view, InputMethodManager.SHOW_FORCED)
    LogStore.append(
        "[keyboard] tampilkan keyboard ($reason), fokus=$focused, " +
            "hasFocus=${view.hasFocus()}, showSoftInput=$shown"
    )
    if (!shown) {
        view.postDelayed({
            val retryFocused = view.requestFocus()
            val retryShown = manager.showSoftInput(view, InputMethodManager.SHOW_FORCED)
            LogStore.append(
                "[keyboard] coba lagi tampilkan keyboard ($reason), " +
                    "fokus=$retryFocused, hasFocus=${view.hasFocus()}, " +
                    "showSoftInput=$retryShown"
            )
        }, 250L)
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
