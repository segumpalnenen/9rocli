package app.ninerocli

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private data class TerminalRequest(
    val key: String,
    val title: String,
    val guestCommand: String
)

@Composable
fun ChatScreen(onTerminalOpenChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { RuntimeManager(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences("9rocli", 0) }
    var acceptEdits by remember { mutableStateOf(prefs.getBoolean("accept_edits", false)) }
    var openRequest by remember { mutableStateOf<TerminalRequest?>(null) }
    var pendingRequest by remember { mutableStateOf<TerminalRequest?>(null) }
    var sessions by remember { mutableStateOf<List<SessionInfo>>(emptyList()) }
    var listVersion by remember { mutableStateOf(0) }
    val active = TerminalSessions.active

    LaunchedEffect(openRequest) {
        onTerminalOpenChange(openRequest != null)
    }
    DisposableEffect(Unit) {
        onDispose { onTerminalOpenChange(false) }
    }
    LaunchedEffect(listVersion, openRequest, active?.running) {
        if (openRequest == null) {
            sessions = withContext(Dispatchers.IO) {
                ClaudeSessions.listSessions(manager.claudeProjectsDir())
            }
        }
    }

    fun openNow(request: TerminalRequest) {
        TerminalSessions.open(request.key, request.title, request.guestCommand, manager)
        openRequest = request
    }

    fun requestOpen(request: TerminalRequest) {
        val current = TerminalSessions.active
        if (current != null && current.running && current.key != request.key) {
            pendingRequest = request
        } else {
            openNow(request)
        }
    }

    if (pendingRequest != null) {
        val pending = pendingRequest!!
        AlertDialog(
            onDismissRequest = { pendingRequest = null },
            title = { Text("Akhiri terminal yang berjalan?") },
            text = {
                Text(
                    "Terminal Claude \"${active?.title ?: ""}\" masih berjalan. " +
                        "Membuka \"${pending.title}\" akan mengakhirinya. " +
                        "Sesi yang sudah tersimpan tetap bisa dilanjutkan dari list."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRequest = null
                    openNow(pending)
                }) { Text("Akhiri dan Buka") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRequest = null }) { Text("Batal") }
            }
        )
    }

    val open = openRequest
    if (open != null) {
        val session = TerminalSessions.active
        if (session != null && session.key == open.key) {
            ClaudeTerminalScreen(
                session = session,
                onBackToList = {
                    openRequest = null
                    listVersion++
                },
                onRestart = {
                    TerminalSessions.closeActive()
                    openNow(open)
                },
                onClose = {
                    TerminalSessions.closeActive()
                    openRequest = null
                    listVersion++
                }
            )
            return
        }
        LaunchedEffect(open.key) {
            openNow(open)
        }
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
                requestOpen(
                    TerminalRequest(
                        key = "baru-" + UUID.randomUUID().toString(),
                        title = "Sesi baru",
                        guestCommand = ClaudeSessions.buildTerminalCommand(null, acceptEdits)
                    )
                )
            }
        }
        if (active != null) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (active.running) "Terminal Claude sedang berjalan"
                        else "Terminal Claude selesai",
                        color = InkText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(active.title, color = MutedText, fontSize = 13.sp)
                    PrimaryGlassButton(text = "Buka Terminal", enabled = true) {
                        openRequest = TerminalRequest(active.key, active.title, active.guestCommand)
                    }
                }
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Chat memakai terminal asli Claude CLI. Provider, model, dan API key " +
                        "diatur di tab Dashboard (CLI Tools, Claude Code, Apply). " +
                        "Di dalam terminal, perintah slash seperti /resume dan /model bekerja seperti di desktop.",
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sesi", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = InkText)
            Text(
                "Muat Ulang",
                color = AccentGreen,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { listVersion++ }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        if (sessions.isEmpty()) {
            Text(
                "Belum ada sesi tersimpan. Sesi baru tercatat di list setelah " +
                    "prompt pertama terkirim di terminal Claude.",
                color = MutedText
            )
        }
        sessions.forEach { session ->
            SessionRow(
                session = session,
                onOpen = {
                    requestOpen(
                        TerminalRequest(
                            key = session.id,
                            title = session.title,
                            guestCommand = ClaudeSessions.buildTerminalCommand(
                                session.id,
                                acceptEdits
                            )
                        )
                    )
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
fun ClaudeTerminalScreen(
    session: PtySession,
    onBackToList: () -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit
) {
    var confirmingEnd by remember(session.key) { mutableStateOf(false) }
    BackHandler { onBackToList() }
    if (confirmingEnd) {
        AlertDialog(
            onDismissRequest = { confirmingEnd = false },
            title = { Text("Akhiri terminal Claude?") },
            text = {
                Text(
                    "Proses Claude akan dihentikan. Sesi yang sudah tersimpan " +
                        "tetap bisa dilanjutkan dari list sesi."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingEnd = false
                    onClose()
                }) { Text("Akhiri") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingEnd = false }) { Text("Batal") }
            }
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GhostGlassButton(text = "List Sesi", enabled = true) { onBackToList() }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    session.title,
                    color = InkText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1
                )
                Text(
                    when {
                        session.running -> "Terminal Claude berjalan"
                        session.exitCode != null ->
                            "Claude ${describeExitCode(session.exitCode ?: 0)}"
                        else -> "Terminal Claude"
                    },
                    color = MutedText,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            if (session.running) {
                GhostGlassButton(text = "Akhiri", enabled = true) { confirmingEnd = true }
            }
        }
        if (!AppState.routerHealthy) {
            Spacer(modifier = Modifier.height(6.dp))
            Text("9Router: ${AppState.routerStatus}", color = DangerRed, fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.height(10.dp))
        ClaudeTerminalView(
            session = session,
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
        if (!session.running) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryGlassButton(
                    text = "Mulai Lagi",
                    enabled = true,
                    modifier = Modifier.weight(1f)
                ) { onRestart() }
                GhostGlassButton(
                    text = "Tutup",
                    enabled = true,
                    modifier = Modifier.weight(1f)
                ) { onClose() }
            }
        }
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
