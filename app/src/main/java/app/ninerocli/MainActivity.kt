package app.ninerocli

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val InkText = Color(0xFFF5F7FA)
val MutedText = Color(0xFFB8C2CC)
val AccentGreen = Color(0xFF34D399)
val AccentBlue = Color(0xFF38BDF8)
val DangerRed = Color(0xFFF87171)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogStore.init(File(filesDir, "logs/app.log"))
        val manager = RuntimeManager(applicationContext)
        manager.ensureDirs()
        AppState.runtimeReady = manager.isInstalled()
        AppState.installedStages = manager.installedStages()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color.White,
                    onPrimary = Color(0xFF0B1220),
                    background = Color(0xFF070B14),
                    surface = Color(0xFF111827),
                    onBackground = InkText,
                    onSurface = InkText
                )
            ) {
                AppScreen()
            }
        }
    }
}

@Composable
fun GlassBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0B1026), Color(0xFF071826), Color(0xFF05070D))
                )
            )
    ) {
        val glowModifier = if (Build.VERSION.SDK_INT >= 31) {
            Modifier.blur(70.dp)
        } else {
            Modifier
        }
        Box(
            modifier = glowModifier
                .size(320.dp)
                .offset(x = (-90).dp, y = (-70).dp)
                .clip(CircleShape)
                .background(Color(0xFF2563EB).copy(alpha = 0.42f))
        )
        Box(
            modifier = glowModifier
                .size(280.dp)
                .align(Alignment.TopEnd)
                .offset(x = 90.dp, y = 120.dp)
                .clip(CircleShape)
                .background(Color(0xFF059669).copy(alpha = 0.34f))
        )
        Box(
            modifier = glowModifier
                .size(260.dp)
                .align(Alignment.BottomStart)
                .offset(x = (-70).dp, y = 80.dp)
                .clip(CircleShape)
                .background(Color(0xFF7C3AED).copy(alpha = 0.30f))
        )
        content()
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.20f),
                        Color.White.copy(alpha = 0.07f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.75f),
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.34f)
                    )
                ),
                shape = shape
            )
            .padding(18.dp)
    ) {
        content()
    }
}

@Composable
fun SolidPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF05080F).copy(alpha = 0.92f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .padding(14.dp)
    ) {
        content()
    }
}

@Composable
fun StatusDot(active: Boolean) {
    Box(
        modifier = Modifier
            .size(11.dp)
            .clip(CircleShape)
            .background(if (active) AccentGreen else DangerRed)
            .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape)
    )
}

@Composable
fun PrimaryGlassButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        enabled = enabled,
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White,
            contentColor = Color(0xFF0B1220),
            disabledContainerColor = Color.White.copy(alpha = 0.22f),
            disabledContentColor = Color.White.copy(alpha = 0.55f)
        ),
        modifier = modifier.height(52.dp)
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GhostGlassButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        enabled = enabled,
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = InkText,
            disabledContentColor = Color.White.copy(alpha = 0.40f)
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.70f), Color.White.copy(alpha = 0.20f))
            )
        ),
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.10f))
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = InkText,
            unfocusedTextColor = InkText,
            focusedLabelColor = AccentBlue,
            unfocusedLabelColor = MutedText,
            focusedBorderColor = Color.White.copy(alpha = 0.80f),
            unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
            focusedContainerColor = Color.White.copy(alpha = 0.10f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.07f),
            cursorColor = AccentBlue
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun AppScreen() {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    val tabs = listOf("Chat", "Beranda", "Dashboard", "Terminal", "Log")
    LaunchedEffect(AppState.runtimeReady) {
        if (AppState.runtimeReady && !AppState.routerRunning && !AppState.routerAutoStartDone) {
            RouterService.start(context)
        }
    }
    GlassBackground {
        if (!AppState.runtimeReady) {
            InstallerScreen()
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (tab) {
                        0 -> ChatScreen()
                        1 -> HomeScreen()
                        2 -> DashboardScreen()
                        3 -> TerminalScreen()
                        else -> LogScreen()
                    }
                }
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { index, label ->
                            val selected = tab == index
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (selected) Color.White.copy(alpha = 0.92f)
                                        else Color.Transparent
                                    )
                                    .clickable { tab = index }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) Color(0xFF0B1220) else InkText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InstallerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { RuntimeManager(context.applicationContext) }
    val logVersion = AppState.logVersion
    val logText = remember(logVersion) { LogStore.lastLines(30) }
    val logScroll = rememberScrollState()
    LaunchedEffect(logVersion) {
        logScroll.scrollTo(logScroll.maxValue)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(18.dp))
        Text("9Rocli", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = InkText)
        Text(
            "Pasang dulu yang diperlukan supaya 9Router dan Claude CLI bisa jalan di HP ini. Sekali pasang saja; setelah selesai aplikasi langsung masuk ke Chat dan 9Router menyala sendiri.",
            color = MutedText
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RuntimeManager.STAGES.forEach { stage ->
                    val done = AppState.installedStages.contains(stage)
                    val running = AppState.installing && AppState.installStage == stage
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatusDot(done)
                        Text(
                            RuntimeManager.STAGE_LABELS[stage] ?: stage,
                            color = InkText,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            when {
                                done -> "Selesai"
                                running -> "Memasang..."
                                else -> "Belum"
                            },
                            color = when {
                                done -> AccentGreen
                                running -> AccentBlue
                                else -> MutedText
                            },
                            fontSize = 13.sp
                        )
                    }
                }
                if (AppState.installing && AppState.installProgress.isNotEmpty()) {
                    Text(AppState.installProgress, color = MutedText, fontSize = 13.sp)
                }
            }
        }
        if (AppState.installError.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(AppState.installError, color = DangerRed, fontSize = 14.sp)
            }
        }
        PrimaryGlassButton(
            text = when {
                AppState.installing -> "Memasang..."
                AppState.installedStages.isEmpty() -> "Pasang Sekarang"
                else -> "Lanjutkan Pemasangan"
            },
            enabled = !AppState.installing,
            modifier = Modifier.fillMaxWidth()
        ) {
            AppState.installing = true
            AppState.installError = ""
            AppState.installProgress = ""
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        manager.install { line -> LogStore.append(line) }
                    }
                    LogStore.append("Pemasangan runtime selesai.")
                } catch (error: Exception) {
                    AppState.installError =
                        "Pemasangan gagal: ${error.message}. Tekan Lanjutkan Pemasangan untuk meneruskan dari tahap yang belum selesai."
                    LogStore.append("Pemasangan gagal: ${error.message}")
                } finally {
                    AppState.installing = false
                    AppState.installStage = ""
                    AppState.installedStages = manager.installedStages()
                    AppState.runtimeReady = manager.isInstalled()
                    if (AppState.runtimeReady && !AppState.routerRunning) {
                        RouterService.start(context)
                    }
                }
            }
        }
        Text(
            "Siapkan storage kosong sekitar 2500000000 byte dan internet stabil. Tahap yang sudah selesai tidak diulang kalau proses putus; membuka aplikasi lagi akan kembali ke layar ini untuk melanjutkan.",
            color = MutedText,
            fontSize = 13.sp
        )
        if (logText.isNotEmpty()) {
            SolidPanel(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(logScroll)
                ) {
                    Text(
                        logText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = Color(0xFFD1FAE5)
                    )
                }
            }
        }
    }
}

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { RuntimeManager(context.applicationContext) }
    var stageCount by remember { mutableStateOf(manager.installedStageCount()) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Text("9Rocli", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = InkText)
        Text(
            "9Router dan Claude CLI asli jalan di HP ini, tanpa Termux dan tanpa komputer.",
            color = MutedText
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusDot(AppState.runtimeReady)
                    Text(
                        "Runtime: " + if (AppState.runtimeReady) "siap" else "belum lengkap ($stageCount dari ${RuntimeManager.STAGES.size} tahap)",
                        color = InkText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusDot(AppState.routerHealthy)
                    Text("9Router: ${AppState.routerStatus}", color = InkText, fontWeight = FontWeight.SemiBold)
                }
                if (AppState.routerLastLine.isNotEmpty()) {
                    Text(AppState.routerLastLine, color = MutedText, fontSize = 12.sp)
                }
                if (AppState.installing) {
                    Text("Tahap: " + (RuntimeManager.STAGE_LABELS[AppState.installStage] ?: AppState.installStage), color = AccentBlue)
                    if (AppState.installProgress.isNotEmpty()) {
                        Text(AppState.installProgress, color = MutedText, fontSize = 13.sp)
                    }
                }
            }
        }
        PrimaryGlassButton(
            text = if (AppState.runtimeReady) "Periksa / Lanjutkan Runtime" else "Pasang Runtime",
            enabled = !AppState.installing,
            modifier = Modifier.fillMaxWidth()
        ) {
            AppState.installing = true
            AppState.installProgress = ""
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        manager.install { line -> LogStore.append(line) }
                    }
                    LogStore.append("Pemasangan runtime selesai.")
                } catch (error: Exception) {
                    LogStore.append("Pemasangan gagal: ${error.message}")
                    LogStore.append("Tekan Pasang Runtime lagi untuk melanjutkan dari tahap yang belum selesai.")
                } finally {
                    AppState.installing = false
                    AppState.installStage = ""
                    AppState.runtimeReady = manager.isInstalled()
                    AppState.installedStages = manager.installedStages()
                    stageCount = manager.installedStageCount()
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryGlassButton(
                text = "Mulai 9Router",
                enabled = AppState.runtimeReady && !AppState.routerRunning,
                modifier = Modifier.weight(1f)
            ) {
                RouterService.start(context)
            }
            GhostGlassButton(
                text = "Berhenti",
                enabled = AppState.routerRunning,
                modifier = Modifier.weight(1f)
            ) {
                RouterService.stop(context)
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Setup pertama mengunduh Ubuntu, Node.js, 9Router, dan Claude. Siapkan storage kosong sekitar 2500000000 byte dan internet stabil. Tahap yang sudah selesai tidak diulang.",
                    color = MutedText,
                    fontSize = 14.sp
                )
                Text(
                    "9Router menyala sendiri saat aplikasi dibuka. Provider, model, dan API key diatur di tab Dashboard (CLI Tools, Claude Code, Apply), lalu chat di tab Chat.",
                    color = MutedText,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DashboardScreen() {
    var reloadKey by remember { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Dashboard 9Router", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = InkText)
            GhostGlassButton(text = "Muat Ulang", enabled = true) { reloadKey++ }
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (!AppState.routerRunning) {
            Text("9Router belum berjalan. Tekan Mulai 9Router di Beranda.", color = MutedText)
            Spacer(modifier = Modifier.height(12.dp))
        } else if (!AppState.routerHealthy) {
            Text("9Router sedang menyalakan. Tunggu sebentar, lalu tekan Muat Ulang.", color = MutedText)
            Spacer(modifier = Modifier.height(12.dp))
        }
        SolidPanel(modifier = Modifier.fillMaxSize()) {
            androidx.compose.runtime.key(reloadKey) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp)),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            webViewClient = WebViewClient()
                            loadUrl("http://127.0.0.1:20128/")
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun TerminalScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { RuntimeManager(context.applicationContext) }
    var command by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var processRef by remember { mutableStateOf<Process?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Terminal", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = InkText)
        if (!AppState.runtimeReady) Text("Runtime belum siap.", color = DangerRed)
        Text(
            "Perintah dijalankan di bash Ubuntu, folder awal /root/workspace. Contoh: node --version",
            color = MutedText,
            fontSize = 14.sp
        )
        GlassTextField(
            value = command,
            onValueChange = { command = it },
            label = "Perintah",
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryGlassButton(
                text = if (running) "Berjalan..." else "Jalankan",
                enabled = !running && command.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                running = true
                output += "\n$ $command\n"
                val sent = command
                scope.launch {
                    try {
                        val code = withContext(Dispatchers.IO) {
                            manager.runGuest(
                                sent,
                                onLine = { line ->
                                    scope.launch(Dispatchers.Main) {
                                        output += line + "\n"
                                    }
                                },
                                registerProcess = { processRef = it }
                            )
                        }
                        output += "[Kode keluar: $code]\n"
                    } catch (error: Exception) {
                        output += "Gagal: ${error.message}\n"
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
        if (output.isNotEmpty()) {
            SolidPanel(modifier = Modifier.fillMaxWidth()) {
                Text(output, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color(0xFFD1FAE5))
            }
        }
    }
}

@Composable
fun LogScreen() {
    val version = AppState.logVersion
    val text = remember(version) { LogStore.text() }
    val scroll = rememberScrollState()
    LaunchedEffect(version) {
        scroll.scrollTo(scroll.maxValue)
    }
    Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
        Text("Log", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = InkText)
        Spacer(modifier = Modifier.height(12.dp))
        SolidPanel(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
            ) {
                Text(
                    if (text.isEmpty()) "Belum ada log." else text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color(0xFFD1FAE5)
                )
            }
        }
    }
}
