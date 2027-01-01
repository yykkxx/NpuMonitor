package com.yykkxx.npumonitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 前台监控服务：
 *  - 优先使用「守护采样进程」：只启动一次 su / Shizuku/Sui 远程 shell，在设备端循环
 *    采样并推送数据块，App 持续读取 stdout，避免每次采样拉起新进程；
 *  - 守护进程连续失败（未授权 / SELinux / 通道异常）时自动回退为逐次采样；
 *  - 支持固定采样间隔与动态采样率（动态模式下守护进程固定 0.2s 采样，App 端按
 *    目标间隔筛选提交）。
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private lateinit var prefs: Prefs

    // ---------------- 守护采样进程状态 ----------------
    private var session: ShellSession? = null
    @Volatile private var sessionBackend: String? = null
    @Volatile private var sessionIntervalSec: String? = null
    private var sessionAttempts = 0
    @Volatile private var lastFailBackend: String? = null
    @Volatile private var persistentDisabled = false
    @Volatile private var persistentDisabledAt = 0L

    // ---------------- 动态采样 ----------------
    private var lastCommitUtil: Int? = null
    private var lastCommitQ6: Int? = null
    private var lastNotifElapsed = 0L

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        OwnUsage.reset()
        Sampler.resetCpu()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat()

        if (intent?.action == ACTION_TOGGLE_OVERLAY) {
            toggleOverlayFromNotification()
            return START_NOT_STICKY
        }

        MonitorRepository.setRunning(true)

        if (prefs.showOverlay) {
            OverlayManager.show(this)
        }

        if (job?.isActive != true) {
            job = scope.launch { monitorLoop() }
        }
        // STICKY：进程被系统回收后自动重启服务，保证后台持续记录不中断
        return START_STICKY
    }

    /** 点击通知：若悬浮窗已显示则隐藏，否则在已授权时显示；未授权则打开应用去授权。 */
    private fun toggleOverlayFromNotification() {
        if (OverlayManager.isVisible()) {
            OverlayManager.hide(this)
        } else if (Settings.canDrawOverlays(this)) {
            prefs.showOverlay = true
            OverlayManager.show(this)
        } else {
            val i = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            try {
                startActivity(i)
            } catch (_: Throwable) {
            }
        }
        val st = MonitorRepository.state.value
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFY_ID, buildNotification("NPU 监视器运行中", notificationText(st)))
        } catch (_: Throwable) {
        }
    }

    private fun notificationText(st: MonitorState): String {
        val npu = st.npu
        return buildString {
            if (npu.utilPct != null) {
                append("NPU ").append(npu.utilPct).append("%")
            } else {
                append(if (st.error != null) "无数据" else "等待数据")
            }
            st.sys.cpuPct?.let { append(" · CPU ").append(String.format("%.0f%%", it)) }
            st.sys.socTempC?.let { append(" · ").append(String.format("%.0f°C", it)) }
            st.backend?.let {
                append(" · ").append(
                    when (it) {
                        "root" -> "Root"
                        "shizuku" -> "Shizuku/Sui"
                        else -> it
                    }
                )
            }
        }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification(
            title = "NPU 监视器运行中",
            text = "正在读取 NPU 利用率…"
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFY_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFY_ID, notification)
            }
        } catch (_: Throwable) {
            try {
                startForeground(NOTIFY_ID, notification)
            } catch (_: Throwable) {
            }
        }
    }

    // ------------------------------------------------------------------
    // 主循环：守护进程优先，失败回退逐次采样
    // ------------------------------------------------------------------
    private suspend fun monitorLoop() {
        while (scope.isActive) {
            if (persistentDisabled) {
                val now = SystemClock.elapsedRealtime()
                if (now - persistentDisabledAt > DAEMON_RETRY_AFTER_MS) {
                    // 定期重试守护进程
                    persistentDisabled = false
                    sessionAttempts = 0
                } else {
                    oneShotCycle()
                    continue
                }
            }
            ensureSession()
            delay(1000)
            checkSessionHealth()
        }
    }

    private fun resolveSessionBackend(): String {
        return when (prefs.backend) {
            "root" -> "root"
            "shizuku" -> "shizuku"
            else -> {
                val lastFail = lastFailBackend
                if (lastFail != null) {
                    // 自动模式：失败后切换通道重试
                    if (lastFail == "root") "shizuku" else "root"
                } else {
                    val cached = Privilege.cachedRoot()
                    if (cached?.granted == true) "root"
                    else if (Privilege.hasShizukuPermission()) "shizuku"
                    else "root"
                }
            }
        }
    }

    private fun formatIntervalSec(ms: Long): String {
        val v = ms / 1000.0
        return if (v >= 1.0 && v == kotlin.math.floor(v)) {
            v.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
        }
    }

    /** 确保守护采样进程与当前通道 / 采样间隔匹配；不匹配则重建。 */
    private suspend fun ensureSession() {
        val wantBackend = resolveSessionBackend()
        val wantIntervalMs = if (prefs.intervalMs <= 0L) {
            // 动态模式：按当前负载选择守护进程采样间隔（空闲 1s，负载 0.2s），
            // 而不是固定 0.2s 空转，显著降低空闲 CPU 占用。
            dynamicIntervalMs(
                lastCommitUtil,
                MonitorRepository.state.value.npu.utilPct,
                lastCommitQ6,
                MonitorRepository.state.value.npu.q6Kcps
            )
        } else {
            prefs.intervalMs
        }
        val wantIntervalSec = formatIntervalSec(wantIntervalMs)

        val s = session
        if (s != null && s.isRunning &&
            sessionBackend == wantBackend &&
            sessionIntervalSec == wantIntervalSec
        ) {
            return
        }

        stopSession()
        val script = Sampler.buildLoopScript(wantIntervalSec)
        val newSession = ShellSession(
            onBlock = { block -> handleDaemonBlock(block, wantBackend) },
            onEvent = { event, msg ->
                when (event) {
                    ShellSession.Event.STARTED -> Unit
                    ShellSession.Event.EXITED, ShellSession.Event.ERROR -> {
                        scope.launch { handleSessionFailure() }
                    }
                }
                msg?.let { android.util.Log.w("NpuMonitor", "daemon: $it") }
            }
        )
        val ok = newSession.start(wantBackend, script)
        if (!ok) {
            handleSessionFailure()
            return
        }
        session = newSession
        sessionBackend = wantBackend
        sessionIntervalSec = wantIntervalSec
    }

    private fun checkSessionHealth() {
        val s = session ?: return
        val now = System.currentTimeMillis()
        val stale = when {
            !s.isRunning -> true
            s.lastOutputAt == 0L && now - s.startedAt > DAEMON_FIRST_OUTPUT_TIMEOUT_MS -> true
            s.lastOutputAt > 0 && now - s.lastOutputAt > DAEMON_STALE_TIMEOUT_MS -> true
            else -> false
        }
        if (stale) {
            scope.launch { handleSessionFailure() }
        }
    }

    private suspend fun handleSessionFailure() {
        stopSession()
        sessionAttempts++
        if (sessionAttempts >= DAEMON_MAX_ATTEMPTS) {
            persistentDisabled = true
            persistentDisabledAt = SystemClock.elapsedRealtime()
            MonitorRepository.onError(
                null,
                "守护采样进程连续失败，已回退逐次采样模式（约 1 分钟后自动重试守护进程）"
            )
        }
        // 下一轮 ensureSession 会按 lastFailBackend 切换通道后重建
    }

    private fun stopSession() {
        session?.stop()
        session = null
        sessionBackend = null
        sessionIntervalSec = null
    }

    /** 守护进程输出一个完整采样块（在读取线程上调用）。 */
    private fun handleDaemonBlock(block: String, backend: String) {
        try {
            val sample = Sampler.parse(block)
            val now = SystemClock.elapsedRealtime()
            val requested = prefs.intervalMs
            val target = if (requested <= 0L) {
                dynamicIntervalMs(lastCommitUtil, sample.npu.utilPct, lastCommitQ6, sample.npu.q6Kcps)
            } else {
                requested
            }

            val (appCpu, appMem) = OwnUsage.sample()
            MonitorRepository.onSample(
                backend,
                sample.copy(appCpuPct = appCpu, appMemMb = appMem)
            )
            MonitorRepository.setCurrentInterval(target)
            lastCommitUtil = sample.npu.utilPct
            lastCommitQ6 = sample.npu.q6Kcps
            sessionAttempts = 0
            lastFailBackend = null

            mainHandler.post {
                val st = MonitorRepository.state.value
                OverlayManager.update(st)
                if (now - lastNotifElapsed >= NOTIFICATION_THROTTLE_MS) {
                    lastNotifElapsed = now
                    updateNotification(st)
                }
            }
        } catch (t: Throwable) {
            MonitorRepository.onError(null, "解析异常：${t.message ?: t.javaClass.simpleName}")
        }
    }

    // ------------------------------------------------------------------
    // 回退路径：逐次采样（每次拉起一个 su / Shizuku 进程）
    // ------------------------------------------------------------------
    private suspend fun oneShotCycle() {
        val begin = SystemClock.elapsedRealtime()
        var curUtil: Int? = null
        var curQ6: Int? = null
        try {
            val script = Sampler.buildScript()
            val res = Privilege.run(script, prefs.backend)
            if (res.ok) {
                val parsed = Sampler.parse(res.stdout)
                val (appCpu, appMem) = OwnUsage.sample()
                curUtil = parsed.npu.utilPct
                curQ6 = parsed.npu.q6Kcps
                MonitorRepository.onSample(
                    res.backend,
                    parsed.copy(appCpuPct = appCpu, appMemMb = appMem)
                )
            } else {
                MonitorRepository.onError(null, res.error ?: "读取失败")
            }
        } catch (t: Throwable) {
            MonitorRepository.onError(null, "采样异常：${t.message ?: t.javaClass.simpleName}")
        }

        mainHandler.post {
            val st = MonitorRepository.state.value
            OverlayManager.update(st)
            val now = SystemClock.elapsedRealtime()
            if (now - lastNotifElapsed >= NOTIFICATION_THROTTLE_MS) {
                lastNotifElapsed = now
                updateNotification(st)
            }
        }

        val elapsed = SystemClock.elapsedRealtime() - begin
        val requested = prefs.intervalMs
        val target = if (requested <= 0L) {
            dynamicIntervalMs(lastCommitUtil, curUtil, lastCommitQ6, curQ6)
        } else {
            requested
        }
        MonitorRepository.setCurrentInterval(target)
        lastCommitUtil = curUtil
        lastCommitQ6 = curQ6
        val waitMs = (target - elapsed).coerceAtLeast(60L)
        delay(waitMs)
    }

    /**
     * 动态采样率：在 2000ms ~ 100ms 之间随负载浮动——
     * 高负载/剧变 100ms（约 10Hz）；较高 200ms；中等 500ms；低 1s；空闲 2s。
     */
    private fun dynamicIntervalMs(
        prevUtil: Int?,
        curUtil: Int?,
        prevQ6: Int?,
        curQ6: Int?
    ): Long {
        val utilJump = if (prevUtil != null && curUtil != null) kotlin.math.abs(curUtil - prevUtil) else 0
        val q6Jump = if (prevQ6 != null && curQ6 != null) kotlin.math.abs(curQ6 - prevQ6) else 0
        return when {
            curUtil == null -> 2000L
            curUtil >= 60 || utilJump >= 15 || q6Jump >= 1500 -> 100L
            curUtil >= 40 || utilJump >= 10 || q6Jump >= 800 -> 200L
            curUtil >= 20 || utilJump >= 5 || q6Jump >= 300 -> 500L
            curUtil >= 8 || utilJump >= 2 -> 1000L
            else -> 2000L
        }
    }

    private fun updateNotification(st: MonitorState) {
        val n = buildNotification("NPU 监视器运行中", notificationText(st))
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFY_ID, n)
        } catch (_: Throwable) {
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        // 点击通知主体：开关悬浮窗
        val toggleIntent = Intent(this, MonitorService::class.java).setAction(ACTION_TOGGLE_OVERLAY)
        val togglePi = PendingIntent.getService(
            this, 0, toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 2, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, MonitorService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_npu)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText("点按通知开关悬浮窗")
            .setContentIntent(togglePi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "打开应用", openPi)
            .addAction(0, "停止监控", stopPi)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "NPU 实时监控",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "NPU 利用率后台监控与悬浮窗通知"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        stopSession()
        RecordStore.close()
        OverlayManager.hide(this)
        MonitorRepository.setRunning(false)
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.yykkxx.npumonitor.action.START"
        const val ACTION_STOP = "com.yykkxx.npumonitor.action.STOP"
        const val ACTION_TOGGLE_OVERLAY = "com.yykkxx.npumonitor.action.TOGGLE_OVERLAY"
        private const val CHANNEL_ID = "npu_monitor"
        private const val NOTIFY_ID = 1001

        /** 守护进程启动后多久没有输出视为失败。 */
        private const val DAEMON_FIRST_OUTPUT_TIMEOUT_MS = 9_000L
        /** 守护进程运行中多久没有输出视为卡死。 */
        private const val DAEMON_STALE_TIMEOUT_MS = 7_000L
        /** 守护进程连续失败多少次后回退逐次采样。 */
        private const val DAEMON_MAX_ATTEMPTS = 3
        /** 回退逐次采样多久后重试守护进程。 */
        private const val DAEMON_RETRY_AFTER_MS = 60_000L
        /** 通知刷新节流。 */
        private const val NOTIFICATION_THROTTLE_MS = 1_000L
    }
}
