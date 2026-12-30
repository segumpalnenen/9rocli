package app.ninerocli

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun ChatScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { RuntimeManager(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences("9rocli", 0) }
    var acceptEdits by remember { mutableStateOf(prefs.getBoolean("accept_edits", false)) }
    var openSessionId by remember { mutableStateOf<String?>(null) }
    var openTitle by remember { mutableStateOf("") }
    var sessions by remember { mutableStateOf<List<SessionInfo>>(emptyList()) }
    var listVersion by remember { mutableStateOf(0) }

    fun saveSettings() {
        prefs.edit()
            .putBoolean("accept_edits", acceptEdits)
            .apply()
    }

    LaunchedEffect(listVersion, openSessionId) {
        if (openSessionId == null) {
            sessions = withContext(Dispatchers.IO) {
                ClaudeSessions.listSessions(manager.claudeProjectsDir())
            }
        }
    }

    if (openSessionId != null) {
        ChatDetailScreen(
            manager = manager,
            sessionId = openSessionId!!,
            title = openTitle,
            acceptEdits = acceptEdits,
            onBack = {
                openSessionId = null
                listVersion++
            }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Chat Claude", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = InkText)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusDot(AppState.routerHealthy)
                    Text("9Router: ${AppState.routerStatus}", color = MutedText, fontSize = 13.sp)
                }
            }
            PrimaryGlassButton(text = "Sesi Baru", enabled = true) {
                saveSettings()
                openSessionId = UUID.randomUUID().toString()
                openTitle = "Sesi baru"
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Provider, model, dan API key diatur di tab Dashboard (CLI Tools, Claude Code, Apply).",
                    color = MutedText,
                    fontSize = 14.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Claude boleh mengubah file", color = InkText, fontSize = 14.sp)
                        Text(
                            "Mode acceptEdits di folder /root/workspace.",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = acceptEdits,
                        onCheckedChange = {
                            acceptEdits = it
                            prefs.edit().putBoolean("accept_edits", it).apply()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF0B1220),
                            checkedTrackColor = AccentGreen,
                            uncheckedThumbColor = InkText,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.18f)
                        )
                    )
                }
            }
        }
        Text("Sesi", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = InkText)
        if (sessions.isEmpty()) {
            Text(
                "Belum ada sesi. Tekan Sesi Baru untuk mulai chat dengan Claude.",
                color = MutedText
            )
        }
        sessions.forEach { session ->
            SessionRow(
                session = session,
                onOpen = {
                    saveSettings()
                    openSessionId = session.id
                    openTitle = session.title
                },
                onDelete = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            try {
                                session.file.delete()
                            } catch (_: Exception) {
                            }
                        }
                        listVersion++
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
fun SessionRow(session: SessionInfo, onOpen: () -> Unit, onDelete: () -> Unit) {
    var confirming by remember(session.id) { mutableStateOf(false) }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.fillMaxWidth().clickable { onOpen() }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        session.title,
                        color = InkText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        "${formatSessionTime(session.lastModified)} · ${session.messageCount} pesan",
                        color = MutedText,
                        fontSize = 12.sp
                    )
                }
            }
            if (confirming) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostGlassButton(text = "Ya, Hapus", enabled = true, modifier = Modifier.weight(1f)) {
                        confirming = false
                        onDelete()
                    }
                    GhostGlassButton(text = "Batal", enabled = true, modifier = Modifier.weight(1f)) {
                        confirming = false
                    }
                }
            } else {
                Text(
                    "Hapus sesi",
                    color = DangerRed,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { confirming = true }
                )
            }
        }
    }
}

fun formatSessionTime(millis: Long): String {
    if (millis <= 0) return "waktu tidak diketahui"
    val format = SimpleDateFormat("d MMM yyyy HH:mm", Locale("in", "ID"))
    return format.format(Date(millis))
}

@Composable
fun ChatDetailScreen(
    manager: RuntimeManager,
    sessionId: String,
    title: String,
    acceptEdits: Boolean,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var entries by remember(sessionId) { mutableStateOf<List<ChatEntry>>(emptyList()) }
    var input by remember(sessionId) { mutableStateOf("") }
    var running by remember(sessionId) { mutableStateOf(false) }
    var streamingText by remember(sessionId) { mutableStateOf("") }
    var streamingTools by remember(sessionId) { mutableStateOf<List<String>>(emptyList()) }
    var errorText by remember(sessionId) { mutableStateOf("") }
    var processRef by remember(sessionId) { mutableStateOf<Process?>(null) }
    val listState = rememberLazyListState()

    fun reload() {
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                val file = manager.sessionFile(sessionId)
                if (file.isFile) {
                    ClaudeSessions.readEntries(file)
                } else {
                    ClaudeSessions.listSessions(manager.claudeProjectsDir())
                        .firstOrNull { it.id == sessionId }
                        ?.let { ClaudeSessions.readEntries(it.file) }
                        ?: emptyList()
                }
            }
        }
    }

    LaunchedEffect(sessionId) { reload() }
    LaunchedEffect(entries.size, streamingText.length, running) {
        val count = entries.size + if (running || streamingText.isNotEmpty()) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GhostGlassButton(text = "Kembali", enabled = true) { onBack() }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = InkText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1
                )
                Text(
                    "Provider dan model diatur di tab Dashboard",
                    color = MutedText,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }
        if (!AppState.routerHealthy) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("9Router: ${AppState.routerStatus}", color = DangerRed, fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (entries.isEmpty() && !running) {
                item {
                    Text(
                        "Tulis pesan pertama untuk Claude. Sesi ini tersimpan dan bisa dilanjutkan kapan saja dari list sesi.",
                        color = MutedText,
                        fontSize = 14.sp
                    )
                }
            }
            items(entries) { entry ->
                ChatBubble(entry)
            }
            if (running || streamingText.isNotEmpty() || streamingTools.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        streamingTools.forEach { tool ->
                            ToolChip(tool)
                        }
                        if (streamingText.isNotEmpty()) {
                            ChatBubble(ChatEntry("assistant", streamingText))
                        }
                        if (running) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(AccentBlue)
                                )
                                Text("Claude sedang bekerja...", color = MutedText, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            if (errorText.isNotEmpty()) {
                item {
                    SolidPanel(modifier = Modifier.fillMaxWidth()) {
                        Text(errorText, color = DangerRed, fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        GlassTextField(
            value = input,
            onValueChange = { input = it },
            label = "Pesan untuk Claude",
            minLines = 1
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryGlassButton(
                text = if (running) "Berjalan..." else "Kirim",
                enabled = !running && input.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                val prompt = input.trim()
                input = ""
                errorText = ""
                streamingText = ""
                streamingTools = emptyList()
                entries = entries + ChatEntry("user", prompt)
                running = true
                scope.launch {
                    var sawDelta = false
                    var sawAssistant = false
                    var resultText = ""
                    var resultError = false
                    val rawLines = mutableListOf<String>()
                    try {
                        val sessionFile: File = manager.sessionFile(sessionId)
                        val resume = withContext(Dispatchers.IO) {
                            sessionFile.isFile ||
                                ClaudeSessions.listSessions(manager.claudeProjectsDir())
                                    .any { it.id == sessionId }
                        }
                        withContext(Dispatchers.IO) { manager.ensureClaudeSettings() }
                        val command = ClaudeSessions.buildClaudeCommand(
                            prompt, sessionId, resume, acceptEdits
                        )
                        val code = withContext(Dispatchers.IO) {
                            manager.runGuestRaw(
                                command,
                                emptyMap(),
                                onLine = { line ->
                                    rawLines.add(line)
                                    val events = ClaudeSessions.parseStreamLine(line)
                                    if (events.isNotEmpty()) {
                                        run {
                                            for (event in events) {
                                                when (event) {
                                                    is StreamEvent.TextDelta -> {
                                                        sawDelta = true
                                                        streamingText += event.text
                                                    }
                                                    is StreamEvent.AssistantText -> {
                                                        if (!sawDelta) {
                                                            sawAssistant = true
                                                            streamingText =
                                                                if (streamingText.isEmpty()) event.text
                                                                else streamingText + "\n\n" + event.text
                                                        }
                                                    }
                                                    is StreamEvent.ToolUse -> {
                                                        streamingTools = streamingTools + event.name
                                                    }
                                                    is StreamEvent.ResultText -> {
                                                        resultText = event.text
                                                        resultError = event.isError
                                                    }
                                                    is StreamEvent.SessionId -> Unit
                                                }
                                            }
                                        }
                                    }
                                },
                                registerProcess = { processRef = it }
                            )
                        }
                        val reloaded = withContext(Dispatchers.IO) {
                            val file = manager.sessionFile(sessionId)
                            if (file.isFile) {
                                ClaudeSessions.readEntries(file)
                            } else {
                                ClaudeSessions.listSessions(manager.claudeProjectsDir())
                                    .firstOrNull { it.id == sessionId }
                                    ?.let { ClaudeSessions.readEntries(it.file) }
                                    ?: emptyList()
                            }
                        }
                        if (resultError && resultText.isNotEmpty()) {
                            errorText = ClaudeSessions.withDashboardGuidance(resultText)
                        } else if (!sawDelta && !sawAssistant && streamingText.isEmpty()) {
                            val raw = ProotCommand.stripAnsi(rawLines.joinToString("\n")).trim()
                            when {
                                resultText.isNotEmpty() -> streamingText = resultText
                                raw.isNotEmpty() -> errorText =
                                    ClaudeSessions.withDashboardGuidance(
                                        "Claude selesai dengan kode keluar $code. Output:\n" +
                                            raw.takeLast(4000)
                                    )
                                code != 0 -> errorText =
                                    "Claude gagal, kode keluar $code, tanpa output. " +
                                        "Periksa 9Router berjalan, lalu atur provider dan model di tab Dashboard."
                            }
                        }
                        if (reloaded.isNotEmpty()) {
                            entries = reloaded
                            streamingText = ""
                            streamingTools = emptyList()
                        }
                    } catch (error: Exception) {
                        errorText = "Gagal menjalankan Claude: ${error.message}"
                    } finally {
                        running = false
                        processRef = null
                    }
                }
            }
            GhostGlassButton(
                text = "Batalkan",
                enabled = running,
                modifier = Modifier.weight(1f)
            ) {
                processRef?.destroy()
            }
        }
    }
}

@Composable
fun ChatBubble(entry: ChatEntry) {
    if (entry.role == "tool") {
        ToolChip(entry.toolName ?: "tool")
        return
    }
    val isUser = entry.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        val shape = RoundedCornerShape(
            topStart = 22.dp,
            topEnd = 22.dp,
            bottomStart = if (isUser) 22.dp else 6.dp,
            bottomEnd = if (isUser) 6.dp else 22.dp
        )
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(
                    if (isUser) {
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.96f), Color.White.copy(alpha = 0.86f))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.20f),
                                Color.White.copy(alpha = 0.07f)
                            )
                        )
                    }
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.75f),
                            Color.White.copy(alpha = 0.16f)
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Text(
                entry.text,
                color = if (isUser) Color(0xFF0B1220) else InkText,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
fun ToolChip(name: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text("Tool: $name", color = MutedText, fontSize = 12.sp)
        }
    }
}
