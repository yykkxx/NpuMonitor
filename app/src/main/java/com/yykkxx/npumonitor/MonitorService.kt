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
import android.os.IBinder
import android.os.SystemClock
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
import kotlinx.coroutines.withContext

/**
 * 前台监控服务：循环执行采样脚本，写入 Repository，并刷新通知与悬浮窗。
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private lateinit var prefs: Prefs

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
        MonitorRepository.setRunning(true)

        if (prefs.showOverlay) {
            OverlayManager.show(this)
        }

        if (job?.isActive != true) {
            startLoop()
        }
        return START_NOT_STICKY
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
            // 个别 ROM 对 FGS 类型校验异常时，退回普通前台通知
            try {
                startForeground(NOTIFY_ID, notification)
            } catch (_: Throwable) {
            }
        }
    }

    private fun startLoop() {
        job = scope.launch {
            while (isActive) {
                val begin = SystemClock.elapsedRealtime()
                try {
                    val script = Sampler.buildScript()
                    val res = Privilege.run(script, prefs.backend)
                    if (res.ok) {
                        val parsed = Sampler.parse(res.stdout)
                        val (appCpu, appMem) = OwnUsage.sample()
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

                withContext(Dispatchers.Main) {
                    val st = MonitorRepository.state.value
                    OverlayManager.update(st)
                    updateNotification(st)
                }

                val elapsed = SystemClock.elapsedRealtime() - begin
                val waitMs = (prefs.intervalMs - elapsed).coerceAtLeast(100L)
                delay(waitMs)
            }
        }
    }

    private fun updateNotification(st: MonitorState) {
        val npu = st.npu
        val text = buildString {
            if (npu.utilPct != null) {
                append("NPU ").append(npu.utilPct).append("%")
            } else {
                append(if (st.error != null) "无数据" else "等待数据")
            }
            st.sys.cpuPct?.let { append(" · CPU ").append(String.format("%.0f%%", it)) }
            st.sys.socTempC?.let { append(" · ").append(String.format("%.0f°C", it)) }
            st.backend?.let { append(" · ").append(if (it == "root") "Root" else "Shizuku") }
        }
        val n = buildNotification("NPU 监视器运行中", text)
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
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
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
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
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
        private const val CHANNEL_ID = "npu_monitor"
        private const val NOTIFY_ID = 1001
    }
}
