package com.yykkxx.npumonitor

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MonitorApp() }
    }
}

// ---------------------------------------------------------------------------
// Material 3 亮 / 暗配色
// ---------------------------------------------------------------------------
private val LightColors = lightColorScheme(
    primary = Color(0xFF00658F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC6E7FF),
    onPrimaryContainer = Color(0xFF001E2D),
    secondary = Color(0xFF50606E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E5F5),
    onSecondaryContainer = Color(0xFF0D1D2A),
    tertiary = Color(0xFF6A4FA3),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE9DDFF),
    onTertiaryContainer = Color(0xFF230F4E),
    background = Color(0xFFF6F9FC),
    onBackground = Color(0xFF17212B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17212B),
    surfaceVariant = Color(0xFFE6EEF4),
    onSurfaceVariant = Color(0xFF465663),
    outline = Color(0xFF75858F),
    outlineVariant = Color(0xFFC5D3DD),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD4F5),
    onPrimary = Color(0xFF003545),
    primaryContainer = Color(0xFF004D66),
    onPrimaryContainer = Color(0xFFBDE9FF),
    secondary = Color(0xFFB39DFF),
    onSecondary = Color(0xFF2A1B55),
    secondaryContainer = Color(0xFF3F2E6E),
    onSecondaryContainer = Color(0xFFE9DDFF),
    tertiary = Color(0xFF7CF5C4),
    onTertiary = Color(0xFF00382B),
    tertiaryContainer = Color(0xFF005141),
    onTertiaryContainer = Color(0xFFA6F2DC),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE6EEF5),
    surface = Color(0xFF111922),
    onSurface = Color(0xFFE6EEF5),
    surfaceVariant = Color(0xFF1C2A36),
    onSurfaceVariant = Color(0xFFA8BAC9),
    outline = Color(0xFF7A8D9C),
    outlineVariant = Color(0xFF334554),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

private data class UpdateUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val available: Boolean = false,
    val info: UpdateChecker.UpdateInfo? = null,
    val progress: Float? = null,
    val status: String = "",
    val latest: String? = null,
    val file: java.io.File? = null
)

private fun startMonitorService(ctx: Context) {
    val i = Intent(ctx, MonitorService::class.java).setAction(MonitorService.ACTION_START)
    ContextCompat.startForegroundService(ctx, i)
}

private fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

private fun fmtTime(ts: Long): String {
    if (ts <= 0L) return "—"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
}

@Composable
private fun SystemBarsEffect(darkMode: Boolean) {
    val view = LocalView.current
    val bg = MaterialTheme.colorScheme.background
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        window.statusBarColor = bg.toArgb()
        window.navigationBarColor = bg.toArgb()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkMode
            isAppearanceLightNavigationBars = !darkMode
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonitorApp() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val state by MonitorRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    var darkMode by remember { mutableStateOf(prefs.darkMode) }
    var intervalMs by remember { mutableStateOf(prefs.intervalMs) }
    var backendPref by remember { mutableStateOf(prefs.backend) }
    var overlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var rootInfo by remember { mutableStateOf(Privilege.cachedRoot()) }
    var rootBusy by remember { mutableStateOf(false) }
    var shizukuText by remember { mutableStateOf(Privilege.shizukuSummary(ctx)) }
    var diagText by remember { mutableStateOf("") }
    var showDiag by remember { mutableStateOf(false) }
    var pendingOverlay by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }

    val currentVersion = remember { UpdateChecker.currentVersion(ctx) }
    var updateUi by remember { mutableStateOf(UpdateUiState()) }
    var updateAutoTriggered by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 服务已先行启动 */ }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(prefs.exportJson().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess { toast(ctx, "设置已备份到文件") }
                .onFailure { toast(ctx, "备份失败：${it.message}") }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text != null && prefs.importJson(text)) {
                intervalMs = prefs.intervalMs
                backendPref = prefs.backend
                darkMode = prefs.darkMode
                if (MonitorRepository.state.value.overlayVisible) OverlayManager.recreate(ctx)
                toast(ctx, "设置已恢复")
            } else {
                toast(ctx, "恢复失败：不是有效的备份文件")
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val history = MonitorRepository.state.value.history
            val csv = CsvExporter.buildCsv(history)
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess { toast(ctx, "CSV 已导出（${history.size} 条采样）") }
                .onFailure { toast(ctx, "导出失败：${it.message}") }
        }
    }

    fun beginMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        startMonitorService(ctx)
    }

    fun showOverlayNow() {
        if (!Settings.canDrawOverlays(ctx)) {
            pendingOverlay = true
            toast(ctx, "请先授予「显示在其他应用上层」权限")
            ctx.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${ctx.packageName}")
                )
            )
            return
        }
        prefs.showOverlay = true
        if (!MonitorRepository.state.value.running) startMonitorService(ctx)
        OverlayManager.show(ctx)
    }

    fun toggleOverlay() {
        if (MonitorRepository.state.value.overlayVisible) {
            OverlayManager.hide(ctx)
        } else {
            showOverlayNow()
        }
    }

    fun toggleDarkMode() {
        darkMode = !darkMode
        prefs.darkMode = darkMode
        if (MonitorRepository.state.value.overlayVisible) OverlayManager.recreate(ctx)
    }

    fun checkRoot() {
        if (rootBusy) return
        rootBusy = true
        scope.launch {
            try {
                rootInfo = Privilege.refreshRoot()
            } catch (t: Throwable) {
                toast(ctx, "Root 检测异常：${t.message}")
            } finally {
                rootBusy = false
            }
        }
    }

    fun requestShizuku() {
        try {
            if (!Privilege.isShizukuBinderAlive()) {
                toast(ctx, "Shizuku/Sui 未连接：请启动 Shizuku 服务，或安装并启用 Sui 模块")
                shizukuText = Privilege.shizukuSummary(ctx)
                return
            }
            if (Privilege.hasShizukuPermission()) {
                shizukuText = Privilege.shizukuSummary(ctx)
                toast(ctx, "Shizuku/Sui 已授权")
                return
            }
            Shizuku.requestPermission(1001)
        } catch (t: Throwable) {
            toast(ctx, "请求 Shizuku/Sui 权限失败：${t.message}")
        }
    }

    fun runDiagnostics() {
        showDiag = true
        diagText = "正在采集诊断信息（期间可能弹出 Root / Shizuku / Sui 授权）…"
        scope.launch {
            diagText = try {
                Privilege.buildDiagnostics(ctx)
            } catch (t: Throwable) {
                "诊断失败：${t.message}\n${t.stackTraceToString().take(1500)}"
            }
        }
    }

    fun downloadUpdate(info: UpdateChecker.UpdateInfo, auto: Boolean) {
        if (updateUi.downloading) return
        updateUi = updateUi.copy(downloading = true, progress = 0f, status = "正在下载 v${info.versionName}…")
        scope.launch {
            val res = UpdateChecker.download(ctx, info) { d, t ->
                mainHandler.post {
                    val p = if (t > 0L) (d.toFloat() / t.toFloat()).coerceIn(0f, 1f) else null
                    updateUi = updateUi.copy(progress = p)
                }
            }
            if (res.success && res.file != null) {
                updateUi = updateUi.copy(
                    downloading = false,
                    progress = 1f,
                    file = res.file,
                    status = "下载完成并通过签名校验（v${info.versionName}）"
                )
                if (auto) {
                    val r = UpdateChecker.install(ctx, res.file)
                    updateUi = updateUi.copy(
                        status = when (r) {
                            "started" -> "已下载并调起系统安装器（v${info.versionName}）"
                            "need_permission" -> "已下载 v${info.versionName}，请允许「安装未知应用」后点击“安装更新”"
                            else -> "已下载 v${info.versionName}：$r"
                        }
                    )
                }
            } else {
                updateUi = updateUi.copy(
                    downloading = false,
                    progress = null,
                    status = res.error ?: "下载失败"
                )
            }
        }
    }

    fun checkUpdate(auto: Boolean) {
        if (updateUi.checking || updateUi.downloading) return
        updateUi = updateUi.copy(
            checking = true,
            status = if (auto) "自动检查更新中…" else "正在检查更新…"
        )
        scope.launch {
            when (val r = UpdateChecker.check(ctx)) {
                is UpdateChecker.CheckResult.Available -> {
                    updateUi = updateUi.copy(
                        checking = false,
                        available = true,
                        info = r.info,
                        latest = r.info.versionName,
                        status = "发现新版本 v${r.info.versionName}"
                    )
                    downloadUpdate(r.info, auto)
                }
                is UpdateChecker.CheckResult.Latest -> {
                    updateUi = updateUi.copy(
                        checking = false,
                        available = false,
                        info = null,
                        file = null,
                        latest = r.versionName,
                        status = "已是最新版本 v${r.versionName}"
                    )
                }
                is UpdateChecker.CheckResult.Failed -> {
                    updateUi = updateUi.copy(
                        checking = false,
                        status = "检查失败：${r.message}"
                    )
                }
            }
        }
    }

    // 进入应用：自动开始监控 + 自动检测 Root 与 Shizuku/Sui 状态
    var notifAsked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!notifAsked) {
            notifAsked = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (!MonitorRepository.state.value.running) {
            startMonitorService(ctx)
        }
        shizukuText = Privilege.shizukuSummary(ctx)
        rootBusy = true
        try {
            rootInfo = Privilege.ensureRoot()
        } catch (t: Throwable) {
            toast(ctx, "Root 检测异常：${t.message}")
        } finally {
            rootBusy = false
            shizukuText = Privilege.shizukuSummary(ctx)
        }
    }

    // 打开应用自动检查更新（GitHub + 镜像）；发现新版本自动下载并校验签名
    LaunchedEffect(Unit) {
        if (!updateAutoTriggered) {
            updateAutoTriggered = true
            kotlinx.coroutines.delay(1500)
            checkUpdate(true)
        }
    }

    // 回到前台刷新权限状态，并确保监控已启动
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayPerm = Settings.canDrawOverlays(ctx)
                shizukuText = Privilege.shizukuSummary(ctx)
                if (!MonitorRepository.state.value.running) {
                    startMonitorService(ctx)
                }
                if (pendingOverlay && overlayPerm) {
                    pendingOverlay = false
                    prefs.showOverlay = true
                    if (!MonitorRepository.state.value.running) startMonitorService(ctx)
                    OverlayManager.show(ctx)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Shizuku / Sui 权限回调 + Binder 连接状态变化
    DisposableEffect(Unit) {
        ShizukuPermissionEvents.listener = { granted ->
            shizukuText = Privilege.shizukuSummary(ctx)
            toast(ctx, if (granted) "Shizuku/Sui 权限已授予" else "Shizuku/Sui 权限被拒绝")
        }
        val received = Shizuku.OnBinderReceivedListener {
            shizukuText = Privilege.shizukuSummary(ctx)
        }
        val dead = Shizuku.OnBinderDeadListener {
            shizukuText = Privilege.shizukuSummary(ctx)
        }
        try {
            Shizuku.addBinderReceivedListenerSticky(received)
            Shizuku.addBinderDeadListener(dead)
        } catch (_: Throwable) {
        }
        onDispose {
            ShizukuPermissionEvents.listener = null
            try {
                Shizuku.removeBinderReceivedListener(received)
                Shizuku.removeBinderDeadListener(dead)
            } catch (_: Throwable) {
            }
        }
    }

    MaterialTheme(colorScheme = if (darkMode) DarkColors else LightColors) {
        SystemBarsEffect(darkMode)
        val cs = MaterialTheme.colorScheme
        val hist = state.history

        val cNpu = cs.primary
        val cHmx = if (darkMode) Color(0xFFB39DFF) else Color(0xFF6A4FA3)
        val cHvx = if (darkMode) Color(0xFF7CF5C4) else Color(0xFF00796B)
        val cWarm = if (darkMode) Color(0xFFFFC66D) else Color(0xFFB26A00)
        val cRose = if (darkMode) Color(0xFFFF8A80) else Color(0xFFC2185B)
        val cCool = if (darkMode) Color(0xFF80D8FF) else Color(0xFF0277BD)

        val npu = state.npu
        val util = npu.utilPct
        val cores = state.sys.cores
        val latestAppMem = hist.lastOrNull { it.appMemMb != null }?.appMemMb
        val latestAppCpu = hist.lastOrNull { it.appCpuPct != null }?.appCpuPct
        val shizukuState = remember(shizukuText) { Privilege.shizukuState(ctx) }
        val effInterval = state.currentIntervalMs
        val intervalText = if (intervalMs <= 0L) {
            if (effInterval > 0L) "动态·${effInterval}ms" else "动态"
        } else {
            "${intervalMs}ms"
        }

        Surface(modifier = Modifier.fillMaxSize(), color = cs.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // ================= 顶部固定区：标题 + 紧凑 NPU 面板 =================
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "NPU 监视器",
                                color = cs.onBackground,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "骁龙 8 Elite · Hexagon HTP / CDSP",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        // 悬浮窗开关（右上角，与暗色模式并列）
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.overlayVisible) cs.primaryContainer
                                    else cs.surfaceContainerHighest
                                )
                                .clickable { toggleOverlay() },
                            contentAlignment = Alignment.Center
                        ) {
                            OverlayGlyph(
                                visible = state.overlayVisible,
                                tint = if (state.overlayVisible) cs.onPrimaryContainer else cs.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(2.dp))
                        Text(
                            if (darkMode) "深色" else "亮色",
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                        Switch(
                            checked = darkMode,
                            onCheckedChange = { toggleDarkMode() },
                            modifier = Modifier.scale(0.78f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    // ---------- 紧凑 NPU 卡片 ----------
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = cs.surfaceContainerLow
                        )
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = util?.let { "$it" } ?: "—",
                                    color = if (util == null) cs.onSurfaceVariant else cs.primary,
                                    fontSize = 42.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 44.sp
                                )
                                Text(
                                    text = "%",
                                    color = cs.onSurfaceVariant,
                                    fontSize = 16.sp,
                                    modifier = Modifier.padding(bottom = 5.dp, start = 2.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.padding(bottom = 5.dp)) {
                                    Text("NPU 利用率", color = cs.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        "更新 ${fmtTime(state.updatedAt)} · 历史 ${hist.size} 点",
                                        color = cs.onSurfaceVariant,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                StatusPill(
                                    text = when {
                                        state.running && state.backend == "root" -> "Root"
                                        state.running && state.backend == "shizuku" ->
                                            if (shizukuState.provider == "Sui") "Sui" else "Shizuku"
                                        state.running -> "运行中"
                                        else -> "未运行"
                                    },
                                    color = if (state.running) cs.primary else cs.onSurfaceVariant
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactMetric("HMX", npu.hmxPct?.let { "$it%" } ?: "—", Modifier.weight(1f))
                                CompactMetric("HVX", npu.hvxPct?.let { "$it%" } ?: "—", Modifier.weight(1f))
                                CompactMetric("Q6", npu.q6Kcps?.let { "$it" } ?: "—", Modifier.weight(1f))
                                CompactMetric(
                                    "CDSP",
                                    npu.clkKhz?.let { "${it / 1000}M" } ?: "—",
                                    Modifier.weight(1f)
                                )
                                CompactMetric(
                                    "HMX 电源",
                                    npu.hmxPower ?: "—",
                                    Modifier.weight(1f)
                                )
                            }

                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LegendDot(cNpu, "NPU")
                                Spacer(Modifier.width(8.dp))
                                LegendDot(cHmx, "HMX")
                                Spacer(Modifier.width(8.dp))
                                LegendDot(cHvx, "HVX")
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (hist.isNotEmpty()) "最近 ${hist.size} 个采样点" else "等待数据",
                                    color = cs.onSurfaceVariant,
                                    fontSize = 9.sp
                                )
                            }
                            Text(
                                "HMXclk ${npu.hmxClkKhz?.let { "${it / 1000}M" } ?: "—"} · LPM ${npu.lpmCount ?: "—"} · 间隔 $intervalText · ${hist.size}/300 点",
                                color = cs.onSurfaceVariant,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            CompactLineChart(
                                series = listOf(
                                    historySeries(hist, "NPU", cNpu) { it.npuPct?.toFloat() },
                                    historySeries(hist, "HMX", cHmx) { it.hmxPct?.toFloat() },
                                    historySeries(hist, "HVX", cHvx) { it.hvxPct?.toFloat() }
                                ),
                                yMax = 100f,
                                modifier = Modifier.fillMaxWidth().height(72.dp)
                            )

                            if (state.error != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    state.error ?: "",
                                    color = cs.error,
                                    fontSize = 10.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                val bannerInfo = updateUi.info
                if (updateUi.available && bannerInfo != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .background(cs.primaryContainer, RoundedCornerShape(12.dp))
                            .clickable { tab = 2 }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            when {
                                updateUi.downloading -> "正在下载新版本 v${bannerInfo.versionName}…"
                                updateUi.file != null -> "新版本 v${bannerInfo.versionName} 已下载 · 点击安装"
                                else -> "发现新版本 v${bannerInfo.versionName} · 点击查看"
                            },
                            color = cs.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("去更新 ›", color = cs.onPrimaryContainer, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ---------- Tab 栏 ----------
                TabRow(
                    selectedTabIndex = tab,
                    containerColor = cs.surface,
                    contentColor = cs.primary
                ) {
                    listOf("概览", "图表", "控制").forEachIndexed { index, title ->
                        Tab(
                            selected = tab == index,
                            onClick = { tab = index },
                            text = {
                                Text(
                                    title,
                                    fontSize = 13.sp,
                                    fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                // ================= Tab 内容区（可滚动） =================
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(top = 12.dp, bottom = 16.dp)
                ) {
                    if (tab == 0) {
                        // ---------------- 概览 ----------------
                        SectionCard(title = "权限状态", subtitle = "打开应用自动检测") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill(
                                    text = when {
                                        rootBusy -> "Root 检测中…"
                                        rootInfo?.granted == true -> "Root 已授权"
                                        else -> "Root 未授权"
                                    },
                                    color = when {
                                        rootInfo?.granted == true -> cs.tertiary
                                        rootBusy -> cs.secondary
                                        else -> cs.onSurfaceVariant
                                    }
                                )
                                StatusPill(
                                    text = when {
                                        !shizukuState.binderAlive -> "Shizuku/Sui 未连接"
                                        shizukuState.granted -> "${shizukuState.provider.ifEmpty { "Shizuku" }} 已授权"
                                        else -> "${shizukuState.provider.ifEmpty { "Shizuku" }} 未授权"
                                    },
                                    color = if (shizukuState.granted) cs.tertiary else cs.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                shizukuText,
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                            if (rootInfo?.granted == true) {
                                Text(
                                    "Root：${rootInfo?.manager} · su ${rootInfo?.suPath ?: "—"} · SELinux ${rootInfo?.selinux ?: "—"}",
                                    color = cs.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        SectionCard(title = "系统占用", subtitle = "CPU / GPU / 内存 / 温度") {
                            Row(Modifier.fillMaxWidth()) {
                                MetricCell("CPU", state.sys.cpuPct?.let { String.format("%.0f%%", it) } ?: "—", "整机", Modifier.weight(1f))
                                MetricCell(
                                    "GPU",
                                    state.sys.gpuPct?.let { String.format("%.0f%%", it) } ?: "—",
                                    state.sys.gpuMhz?.let { "${it} MHz" } ?: "Adreno",
                                    Modifier.weight(1f)
                                )
                                MetricCell(
                                    "内存",
                                    state.sys.memPct?.let { String.format("%.0f%%", it) } ?: "—",
                                    state.sys.memUsedMb?.let { m ->
                                        state.sys.memTotalMb?.let { t -> "${m}/${t} MB" } ?: "$m MB"
                                    } ?: "占用",
                                    Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth()) {
                                MetricCell("SoC 温度", state.sys.socTempC?.let { String.format("%.1f°C", it) } ?: "—", "热区最高", Modifier.weight(1f))
                                MetricCell("电池温度", state.sys.batteryTempC?.let { String.format("%.1f°C", it) } ?: "—", "电池", Modifier.weight(1f))
                                MetricCell("热区数量", state.sys.tempList.size.toString(), "可读 thermal", Modifier.weight(1f))
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        SectionCard(
                            title = "CPU 各核心",
                            subtitle = "整机 ${state.sys.cpuPct?.let { String.format("%.0f%%", it) } ?: "—"} · ${cores.size} 核"
                        ) {
                            if (cores.isEmpty()) {
                                Text(
                                    "未读取到各核心数据（部分 ROM 的 /proc/stat 可能受限）",
                                    color = cs.onSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            } else {
                                CoreCpuGrid(cores)
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        SectionCard(title = "运行信息") {
                            InfoRow("设备", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
                            InfoRow("系统", "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
                            InfoRow("数据节点", "${Sampler.findDebugfs()}/sysmon_subsystem_stats/master_cdsp_stats")
                            InfoRow("历史窗口", "${hist.size} 点 / 最多 300 点 · 采样 ${state.sampleCount} 次")
                            InfoRow(
                                "本应用占用",
                                "CPU ${latestAppCpu?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"} · " +
                                    "内存 ${latestAppMem?.let { String.format(Locale.US, "%.1f MB", it) } ?: "—"}"
                            )
                            InfoRow("采样间隔", intervalText)
                            InfoRow(
                                "HMX 详细",
                                "频率 ${npu.hmxClkKhz?.let { "${it / 1000} MHz" } ?: "—"} · LPM 进入 ${npu.lpmCount ?: "—"} 次"
                            )
                        }
                    } else if (tab == 1) {
                        // ---------------- 图表 ----------------
                        LineChartCard(
                            title = "NPU 利用率曲线",
                            subtitle = "最近 ${hist.size} 个采样点 · NPU / HMX / HVX",
                            series = listOf(
                                historySeries(hist, "NPU", cNpu) { it.npuPct?.toFloat() },
                                historySeries(hist, "HMX", cHmx) { it.hmxPct?.toFloat() },
                                historySeries(hist, "HVX", cHvx) { it.hvxPct?.toFloat() }
                            ),
                            yMax = 100f,
                            unit = "%",
                            decimals = 0,
                            chartHeight = 170.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        // CPU 各核心曲线（动态列数，最多展示 8 核）
                        val coreCount = maxOf(
                            1,
                            hist.maxOfOrNull { it.corePct.size } ?: 0
                        ).coerceAtMost(8)
                        val coreColors = listOf(cNpu, cHmx, cHvx, cWarm, cCool, cRose, Color(0xFF7CB342), Color(0xFFFF7043))
                        LineChartCard(
                            title = "CPU 各核心曲线",
                            subtitle = "core0…core${coreCount - 1} 利用率",
                            series = (0 until coreCount).map { i ->
                                historySeries(hist, "CPU$i", coreColors[i % coreColors.size]) { p ->
                                    p.corePct.getOrNull(i)
                                }
                            },
                            yMax = 100f,
                            unit = "%",
                            decimals = 0,
                            primaryFill = false,
                            chartHeight = 130.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        val q6Peak = hist.mapNotNull { it.q6Kcps }.maxOrNull() ?: 0
                        LineChartCard(
                            title = "Q6 标量负载曲线",
                            subtitle = "Average Q6 load（KCPS）",
                            series = listOf(historySeries(hist, "Q6", cWarm) { it.q6Kcps?.toFloat() }),
                            yMax = max(1000f, ceil(q6Peak / 1000f) * 1000f),
                            unit = " KCPS",
                            decimals = 0,
                            extraLine = "峰值 ${q6Peak} KCPS",
                            chartHeight = 110.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        // 频率曲线：CDSP / HMX / GPU
                        val freqMax = maxOf(
                            1000f,
                            hist.flatMap { listOfNotNull(it.cdspKhz, it.hmxClkHz) }
                                .maxOrNull()?.let { (it / 1000f).coerceAtLeast(0f) } ?: 0f,
                            hist.mapNotNull { it.gpuMhz }.maxOrNull()?.toFloat() ?: 0f
                        )
                        LineChartCard(
                            title = "频率曲线",
                            subtitle = "CDSP / HMX / GPU（MHz）",
                            series = listOf(
                                historySeries(hist, "CDSP", cNpu) { it.cdspKhz?.let { v -> v / 1000f } },
                                historySeries(hist, "HMX", cHmx) { it.hmxClkHz?.let { v -> v / 1000f } },
                                historySeries(hist, "GPU", cCool) { it.gpuMhz?.toFloat() }
                            ),
                            yMax = max(1000f, ceil(freqMax / 500f) * 500f),
                            unit = " MHz",
                            decimals = 0,
                            primaryFill = false,
                            chartHeight = 120.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        LineChartCard(
                            title = "系统占用曲线",
                            subtitle = "CPU / GPU / 内存",
                            series = listOf(
                                historySeries(hist, "CPU", cWarm) { it.cpuPct },
                                historySeries(hist, "GPU", cHmx) { it.gpuPct },
                                historySeries(hist, "内存", cHvx) { it.memPct }
                            ),
                            yMax = 100f,
                            unit = "%",
                            decimals = 0,
                            chartHeight = 120.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        val tempPeak = hist.flatMap { listOfNotNull(it.socTempC, it.battTempC) }.maxOrNull() ?: 0f
                        LineChartCard(
                            title = "温度曲线",
                            subtitle = "SoC 最高温 / 电池温度",
                            series = listOf(
                                historySeries(hist, "SoC", cWarm) { it.socTempC },
                                historySeries(hist, "电池", cCool) { it.battTempC }
                            ),
                            yMax = max(50f, ceil(tempPeak / 10f) * 10f + 5f),
                            unit = "°C",
                            decimals = 1,
                            extraLine = "峰值 ${String.format(Locale.US, "%.1f", tempPeak)}°C",
                            chartHeight = 110.dp
                        )

                        Spacer(Modifier.height(10.dp))

                        LineChartCard(
                            title = "本应用占用曲线",
                            subtitle = "监视器自身 CPU 占用（/proc/self/stat）",
                            series = listOf(historySeries(hist, "本应用 CPU", cRose) { it.appCpuPct }),
                            yMax = 100f,
                            unit = "%",
                            decimals = 2,
                            extraLine = "内存 ${latestAppMem?.let { String.format(Locale.US, "%.1f MB", it) } ?: "—"}",
                            chartHeight = 110.dp
                        )
                    } else {
                        // ---------------- 控制 ----------------
                        SectionCard(title = "应用更新", subtitle = "当前 v$currentVersion") {
                            Text(
                                updateUi.status.ifEmpty { "启动时自动检查 GitHub 与镜像源；发现新版本会自动下载并校验签名。" },
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                            if (updateUi.progress != null) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { (updateUi.progress ?: 0f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = cs.primary,
                                    trackColor = cs.surfaceVariant,
                                    strokeCap = StrokeCap.Round
                                )
                            }
                            val cardInfo = updateUi.info
                            if (updateUi.available && cardInfo != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "最新版本 v${cardInfo.versionName}",
                                    color = cs.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (cardInfo.notes.isNotBlank()) {
                                    Text(
                                        cardInfo.notes.take(260),
                                        color = cs.onSurfaceVariant,
                                        fontSize = 10.sp,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = {
                                        val f = updateUi.file
                                        val info = updateUi.info
                                        if (f != null) {
                                            val r = UpdateChecker.install(ctx, f)
                                            updateUi = updateUi.copy(
                                                status = when (r) {
                                                    "started" -> "已调起系统安装器"
                                                    "need_permission" -> "请允许「安装未知应用」后再次点击“安装更新”"
                                                    else -> r
                                                }
                                            )
                                        } else if (info != null) {
                                            downloadUpdate(info, false)
                                        } else {
                                            checkUpdate(false)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    enabled = !updateUi.checking && !updateUi.downloading
                                ) {
                                    Text(
                                        when {
                                            updateUi.file != null -> "安装更新"
                                            updateUi.available -> "下载并更新"
                                            else -> "检查更新"
                                        },
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                                if (updateUi.available || updateUi.file != null) {
                                    OutlinedButton(
                                        onClick = { checkUpdate(false) },
                                        modifier = Modifier.weight(1f),
                                        enabled = !updateUi.checking && !updateUi.downloading
                                    ) { Text("重新检查", fontSize = 12.sp) }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "更新源：GitHub Releases 与镜像（raw / jsDelivr / gh-proxy / ghfast / ghproxy）；下载后校验包名、版本与签名。安装需允许「安装未知应用」。",
                                color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                                fontSize = 10.sp
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        SectionCard(title = "监控控制") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        if (MonitorRepository.state.value.running) {
                                            ctx.stopService(Intent(ctx, MonitorService::class.java))
                                        } else {
                                            beginMonitor()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (state.running) cs.errorContainer else cs.primary,
                                        contentColor = if (state.running) cs.onErrorContainer else cs.onPrimary
                                    )
                                ) {
                                    Text(if (state.running) "停止监控" else "开始监控", fontWeight = FontWeight.Bold)
                                }
                                FilledTonalButton(
                                    onClick = { toggleOverlay() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (state.overlayVisible) "隐藏悬浮窗" else "显示悬浮窗")
                                }
                            }
                            if (!overlayPerm) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "尚未授予悬浮窗权限：点击「显示悬浮窗」会跳转系统授权页。",
                                    color = cs.error,
                                    fontSize = 11.sp
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            Text("采样间隔", color = cs.onSurfaceVariant, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                listOf(0L to "动态", 100L to "0.1s", 200L to "0.2s", 500L to "0.5s").forEachIndexed { i, (ms, label) ->
                                    SegmentedButton(
                                        selected = intervalMs == ms,
                                        onClick = {
                                            intervalMs = ms
                                            prefs.intervalMs = ms
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 4),
                                        label = { Text(label, fontSize = 11.sp, maxLines = 1) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                listOf(1000L to "1s", 2000L to "2s", 5000L to "5s").forEachIndexed { i, (ms, label) ->
                                    SegmentedButton(
                                        selected = intervalMs == ms,
                                        onClick = {
                                            intervalMs = ms
                                            prefs.intervalMs = ms
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                                        label = { Text(label, fontSize = 11.sp, maxLines = 1) }
                                    )
                                }
                            }
                            Text(
                                "动态模式在 2s~0.1s 浮动：≥60% 或跳变 ≥15% → 0.1s；≥40%/≥10% → 0.2s；≥20%/≥5% → 0.5s；≥8% → 1s；空闲 → 2s。",
                                color = cs.onSurfaceVariant,
                                fontSize = 10.sp
                            )

                            Spacer(Modifier.height(10.dp))
                            Text("权限通道", color = cs.onSurfaceVariant, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                listOf("auto" to "自动", "root" to "仅 Root", "shizuku" to "仅 Shizuku/Sui").forEachIndexed { i, (key, label) ->
                                    SegmentedButton(
                                        selected = backendPref == key,
                                        onClick = {
                                            backendPref = key
                                            prefs.backend = key
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                                        label = { Text(label, fontSize = 11.sp, maxLines = 1) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "自动模式：Root 已授权时优先 Root，否则优先 Shizuku/Sui；两者互为回退。Sui 为 Magisk 模块形态的 Shizuku API，无需单独启动服务。",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp
                            )

                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    if (MonitorRepository.state.value.history.isEmpty()) {
                                        toast(ctx, "暂无采样数据，先开始监控再导出")
                                    } else {
                                        val name = "npu_monitor_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv"
                                        csvLauncher.launch(name)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer
                                )
                            ) {
                                Text("导出 CSV（含各核心数据）", fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { exportLauncher.launch("npu_monitor_backup.json") },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 10.dp)
                                ) { Text("备份设置", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 10.dp)
                                ) { Text("恢复设置", fontSize = 12.sp) }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { runDiagnostics() },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 10.dp)
                            ) { Text("诊断信息 / 权限检测", fontSize = 13.sp) }
                        }

                        Spacer(Modifier.height(10.dp))

                        SectionCard(title = "权限与运行环境") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(
                                    text = when {
                                        rootBusy -> "Root 检测中…"
                                        rootInfo?.granted == true -> "Root 已授权"
                                        else -> "Root 未授权"
                                    },
                                    color = when {
                                        rootInfo?.granted == true -> cs.tertiary
                                        rootBusy -> cs.secondary
                                        else -> cs.onSurfaceVariant
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                StatusPill(
                                    text = when {
                                        !shizukuState.binderAlive -> "Shizuku/Sui 未连接"
                                        shizukuState.granted -> "${shizukuState.provider.ifEmpty { "Shizuku" }} 已授权"
                                        else -> "${shizukuState.provider.ifEmpty { "Shizuku" }} 未授权"
                                    },
                                    color = if (shizukuState.granted) cs.tertiary else cs.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                rootInfo?.let { info ->
                                    if (info.granted) {
                                        "管理器：${info.manager} · su：${info.suPath ?: "—"} · SELinux：${info.selinux ?: "—"}" +
                                            if (info.suiModule) " · 检测到 Sui 模块" else ""
                                    } else {
                                        "尚未取得 Root。点击下方按钮会触发 su 授权弹窗。"
                                    }
                                } ?: "正在检测 Root 权限…",
                                color = cs.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(shizukuText, color = cs.onSurfaceVariant, fontSize = 12.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "支持 Shizuku（ADB/root 启动）与 Sui（Magisk 模块，开机即用）。Sui 与 Shizuku 共用同一套 Shizuku API；若两者同时存在，请停用独立 Shizuku 以免冲突。",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(
                                    onClick = { checkRoot() },
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (rootBusy) "检测中…" else "检测 Root", fontSize = 12.sp) }
                                FilledTonalButton(
                                    onClick = { requestShizuku() },
                                    modifier = Modifier.weight(1f)
                                ) { Text("授权 Shizuku/Sui", fontSize = 12.sp) }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            "数据源：${Sampler.findDebugfs()}/sysmon_subsystem_stats/master_cdsp_stats\n" +
                                "NPU 利用率 = max(HMX, HVX)，由内核 sysmon 驱动换算后输出。",
                            color = cs.onSurfaceVariant.copy(alpha = 0.75f),
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }
        }

        if (showDiag) {
            Dialog(onDismissRequest = { showDiag = false }) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cs.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "诊断 / 权限报告",
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Text(
                                text = diagText,
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 15.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 380.dp)
                                    .verticalScroll(rememberScrollState())
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("NPU 诊断", diagText))
                                    toast(ctx, "已复制到剪贴板")
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) { Text("复制", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = {
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "NPU 监视器诊断报告")
                                        putExtra(Intent.EXTRA_TEXT, diagText)
                                    }
                                    ctx.startActivity(Intent.createChooser(send, "分享诊断报告"))
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) { Text("分享", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { showDiag = false },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) { Text("关闭", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 复用组件
// ---------------------------------------------------------------------------
@Composable
private fun SectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(containerColor = cs.surfaceContainerLow)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                if (subtitle != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        subtitle,
                        color = cs.onSurfaceVariant,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun CompactMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        Text(label, color = cs.onSurfaceVariant, fontSize = 9.sp, maxLines = 1)
        Text(
            value,
            color = cs.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(7.dp).height(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(3.dp))
        Text(label, color = cs.onSurfaceVariant, fontSize = 9.sp)
    }
}

@Composable
private fun MetricCell(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.padding(vertical = 2.dp)) {
        Text(label, color = cs.onSurfaceVariant, fontSize = 11.sp)
        Text(value, color = cs.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = cs.onSurfaceVariant.copy(alpha = 0.8f), fontSize = 10.sp)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = cs.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.width(72.dp))
        Text(value, color = cs.onSurface, fontSize = 11.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CoreCpuGrid(cores: List<CoreCpu>) {
    val cs = MaterialTheme.colorScheme
    Column {
        cores.sortedBy { it.index }.chunked(4).forEach { rowCores ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowCores.forEach { c ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(cs.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("CPU${c.index}", color = cs.onSurfaceVariant, fontSize = 10.sp)
                            Spacer(Modifier.weight(1f))
                            Text(
                                c.freqMhz?.let { f ->
                                    if (f >= 1000) String.format(Locale.US, "%.1fG", f / 1000f) else "${f}M"
                                } ?: "",
                                color = cs.onSurfaceVariant,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            c.pct?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(cs.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(50))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(((c.pct ?: 0f) / 100f).coerceIn(0f, 1f))
                                    .height(4.dp)
                                    .background(cs.primary, RoundedCornerShape(50))
                            )
                        }
                    }
                }
                repeat(4 - rowCores.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

/** 悬浮窗开关图标：主窗口框 + 右下角悬浮小窗（显示时实心高亮，隐藏时仅描边）。 */
@Composable
private fun OverlayGlyph(visible: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(19.dp)) {
        val cw = size.width
        val ch = size.height
        // 主窗口
        drawRoundRect(
            color = tint,
            topLeft = Offset(cw * 0.06f, ch * 0.14f),
            size = Size(cw * 0.88f, ch * 0.68f),
            cornerRadius = CornerRadius(2.6.dp.toPx()),
            style = Stroke(width = 1.7.dp.toPx())
        )
        // 右下角悬浮小窗
        val smallTop = Offset(cw * 0.42f, ch * 0.44f)
        val smallSize = Size(cw * 0.48f, ch * 0.42f)
        val smallRadius = CornerRadius(1.8.dp.toPx())
        if (visible) {
            drawRoundRect(
                color = tint,
                topLeft = smallTop,
                size = smallSize,
                cornerRadius = smallRadius
            )
        } else {
            drawRoundRect(
                color = tint.copy(alpha = 0.55f),
                topLeft = smallTop,
                size = smallSize,
                cornerRadius = smallRadius,
                style = Stroke(width = 1.3.dp.toPx())
            )
        }
    }
}
