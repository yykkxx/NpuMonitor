package com.yykkxx.npumonitor

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.max

/**
 * Scene 风格悬浮监控窗（支持亮/暗主题）：
 *  - 可拖动（按住标题栏或大数字区域）
 *  - 内置 NPU 实时曲线；展开后显示系统占用曲线、温度曲线与详细数值
 *  - 点击“收起/展开”切换紧凑/详细模式
 *  - 点击“×”关闭悬浮窗（后台监控继续，可在应用内重新打开）
 */
object OverlayManager {

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var card: LinearLayout? = null
    private var tvUtil: TextView? = null
    private var tvState: TextView? = null
    private var pb: ProgressBar? = null
    private var tvRow1: TextView? = null
    private var tvRow2: TextView? = null
    private var tvRow3: TextView? = null
    private var tvRow4: TextView? = null
    private var tvRow5: TextView? = null
    private var tvMsg: TextView? = null
    private var btnExpand: TextView? = null
    private var detail: LinearLayout? = null
    private var sparkNpu: SparklineView? = null
    private var sparkSys: SparklineView? = null
    private var sparkTemp: SparklineView? = null

    private data class Theme(
        val bg: Int,
        val stroke: Int,
        val text: Int,
        val dim: Int,
        val accent: Int,
        val secondary: Int,
        val tertiary: Int,
        val grid: Int,
        val warn: Int,
        val bad: Int,
        val barBg: Int
    )

    private fun themeFor(dark: Boolean): Theme = if (dark) {
        Theme(
            bg = 0xE6101822.toInt(),
            stroke = 0x555BE1FF,
            text = 0xFFEAF2F8.toInt(),
            dim = 0xFF8FA3B5.toInt(),
            accent = 0xFF5BE1FF.toInt(),
            secondary = 0xFFB39DFF.toInt(),
            tertiary = 0xFF7CF5C4.toInt(),
            grid = 0x26FFFFFF,
            warn = 0xFFFFC66D.toInt(),
            bad = 0xFFFF6B6B.toInt(),
            barBg = 0x33FFFFFF
        )
    } else {
        Theme(
            bg = 0xF5FFFFFF.toInt(),
            stroke = 0x806BA7C4.toInt(),
            text = 0xFF10202A.toInt(),
            dim = 0xFF5B6B78.toInt(),
            accent = 0xFF00658F.toInt(),
            secondary = 0xFF6A4FA3.toInt(),
            tertiary = 0xFF00796B.toInt(),
            grid = 0x22000000,
            warn = 0xFFA65D00.toInt(),
            bad = 0xFFB3261E.toInt(),
            barBg = 0x22000000
        )
    }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun show(context: Context) {
        main.post { showInternal(context.applicationContext) }
    }

    /** 悬浮窗当前是否显示（供通知栏开关使用）。 */
    fun isVisible(): Boolean = card != null

    /** 主题切换后重建悬浮窗（保留位置与显示状态）。 */
    fun recreate(context: Context) {
        val ctx = context.applicationContext
        main.post {
            removeInternal()
            showInternal(ctx)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showInternal(ctx: Context) {
        if (card != null) return
        if (!Settings.canDrawOverlays(ctx)) {
            Prefs(ctx).showOverlay = false
            MonitorRepository.setOverlayVisible(false)
            return
        }
        val dark = Prefs(ctx).darkMode
        val th = themeFor(dark)
        val expanded = Prefs(ctx).overlayExpanded
        // 窗口宽度必须写死为像素值：WindowManager 的 WRAP_CONTENT 会让 MATCH_PARENT 子视图
        // 按屏幕宽度测量，导致卡片被撑满屏幕。取屏宽的 30%（介于 1/4 与 1/3 之间）。
        val screenW = ctx.resources.displayMetrics.widthPixels
        val cardW = (screenW * 0.30f).toInt().coerceIn(dp(ctx, 92), dp(ctx, 140))

        val w = WindowManager.LayoutParams(
            cardW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Prefs(ctx).overlayX
            y = Prefs(ctx).overlayY
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(cardW, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(dp(ctx, 6), dp(ctx, 5), dp(ctx, 6), dp(ctx, 5))
            background = GradientDrawable().apply {
                setColor(th.bg)
                cornerRadius = dp(ctx, 12).toFloat()
                setStroke(dp(ctx, 1), th.stroke)
            }
        }

        // ---------- 标题栏 ----------
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragArea = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2))
        }
        val tvTitle = TextView(ctx).apply {
            text = "NPU"
            textSize = 10f
            setTextColor(th.accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val tvSub = TextView(ctx).apply {
            text = " 监控"
            textSize = 8f
            setTextColor(th.dim)
        }
        dragArea.addView(tvTitle)
        dragArea.addView(tvSub)

        val expandBtn = TextView(ctx).apply {
            text = if (expanded) "▴" else "▾"
            textSize = 8f
            setTextColor(th.dim)
            setPadding(dp(ctx, 3), dp(ctx, 1), dp(ctx, 3), dp(ctx, 1))
        }
        val closeBtn = TextView(ctx).apply {
            text = "×"
            textSize = 12f
            setTextColor(th.dim)
            setPadding(dp(ctx, 4), dp(ctx, 0), dp(ctx, 1), dp(ctx, 0))
            setOnClickListener { hide(ctx) }
        }
        header.addView(dragArea)
        header.addView(expandBtn)
        header.addView(closeBtn)
        root.addView(header)

        // ---------- 大数字 ----------
        val bigRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, dp(ctx, 2), 0, 0)
        }
        val utilTv = TextView(ctx).apply {
            text = "—"
            textSize = 20f
            setTextColor(th.text)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val unitTv = TextView(ctx).apply {
            text = "%"
            textSize = 9f
            setTextColor(th.dim)
            setPadding(dp(ctx, 1), 0, 0, dp(ctx, 2))
        }
        val stateTv = TextView(ctx).apply {
            text = "等待数据"
            textSize = 9f
            setTextColor(th.dim)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                gravity = Gravity.END
                bottomMargin = dp(ctx, 3)
            }
            gravity = Gravity.END
        }
        bigRow.addView(utilTv)
        bigRow.addView(unitTv)
        root.addView(bigRow)

        // ---------- 进度条 ----------
        val bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 2))
            progressTintList = ColorStateList.valueOf(th.accent)
            progressBackgroundTintList = ColorStateList.valueOf(th.barBg)
        }
        root.addView(bar)

        // ---------- NPU 曲线（始终显示） ----------
        val npuChart = SparklineView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 22)
            ).apply { topMargin = dp(ctx, 3) }
        }
        root.addView(npuChart)

        // ---------- 展开区域 ----------
        val detailBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(ctx, 3), 0, 0)
            visibility = if (expanded) View.VISIBLE else View.GONE
        }

        fun caption(text: String): TextView = TextView(ctx).apply {
            this.text = text
            textSize = 7.5f
            setTextColor(th.dim)
            setPadding(0, dp(ctx, 1), 0, 0)
        }

        val sysChart = SparklineView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 14)
            )
        }
        val tempChart = SparklineView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 10)
            )
        }
        detailBox.addView(caption("系统 CPU/GPU/内存"))
        detailBox.addView(sysChart)
        detailBox.addView(caption("温度 SoC/电池"))
        detailBox.addView(tempChart)

        fun line(size: Float, color: Int): TextView = TextView(ctx).apply {
            textSize = size
            setTextColor(color)
            setPadding(0, dp(ctx, 1), 0, dp(ctx, 1))
            text = "—"
        }
        val r1 = line(8f, th.text)
        val r2 = line(8f, th.text)
        val r3 = line(7.5f, th.dim)
        val r4 = line(7.5f, th.dim)
        val r5 = line(7.5f, th.dim)
        val msg = line(7f, th.warn)
        detailBox.addView(r1)
        detailBox.addView(r2)
        detailBox.addView(r3)
        detailBox.addView(r4)
        detailBox.addView(r5)
        detailBox.addView(msg)
        root.addView(detailBox)

        // ---------- 拖动 ----------
        val dragListener = DragListener(ctx)
        dragArea.setOnTouchListener(dragListener)
        bigRow.setOnTouchListener(dragListener)

        expandBtn.setOnClickListener {
            val nowExpanded = detailBox.visibility != View.VISIBLE
            detailBox.visibility = if (nowExpanded) View.VISIBLE else View.GONE
            expandBtn.text = if (nowExpanded) "▴" else "▾"
            Prefs(ctx).overlayExpanded = nowExpanded
            try {
                wm?.updateViewLayout(root, w)
            } catch (_: Throwable) {
            }
        }

        val windowManager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = windowManager
        card = root
        tvUtil = utilTv
        tvState = stateTv
        pb = bar
        tvRow1 = r1
        tvRow2 = r2
        tvRow3 = r3
        tvRow4 = r4
        tvRow5 = r5
        tvMsg = msg
        btnExpand = expandBtn
        detail = detailBox
        sparkNpu = npuChart
        sparkSys = sysChart
        sparkTemp = tempChart

        try {
            windowManager.addView(root, w)
            MonitorRepository.setOverlayVisible(true)
            update(MonitorRepository.state.value)
        } catch (_: Throwable) {
            card = null
            wm = null
            Prefs(ctx).showOverlay = false
            MonitorRepository.setOverlayVisible(false)
        }
    }

    fun hide(context: Context) {
        val ctx = context.applicationContext
        Prefs(ctx).showOverlay = false
        main.post {
            removeInternal()
            MonitorRepository.setOverlayVisible(false)
        }
    }

    private fun removeInternal() {
        val c = card ?: return
        card = null
        try {
            wm?.removeView(c)
        } catch (_: Throwable) {
        }
        wm = null
        tvUtil = null
        tvState = null
        pb = null
        tvRow1 = null
        tvRow2 = null
        tvRow3 = null
        tvRow4 = null
        tvRow5 = null
        tvMsg = null
        btnExpand = null
        detail = null
        sparkNpu = null
        sparkSys = null
        sparkTemp = null
    }

    private var lastUpdateAt = 0L

    fun update(state: MonitorState) {
        main.post {
            val c = card ?: return@post
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastUpdateAt < 250L) return@post
            lastUpdateAt = now
            val ctx = c.context
            val th = themeFor(Prefs(ctx).darkMode)
            val npu = state.npu
            val history = state.history.takeLast(60)

            tvUtil?.text = npu.utilPct?.toString() ?: "—"
            pb?.progress = npu.utilPct ?: 0

            tvState?.text = when {
                state.error != null && !npu.valid -> "无数据"
                state.backend == "root" -> "Root"
                state.backend == "shizuku" -> "Shizuku"
                state.running -> "监控中"
                else -> "未运行"
            }
            tvState?.setTextColor(if (state.error != null && !npu.valid) th.bad else th.dim)

            // NPU 曲线
            sparkNpu?.setData(
                listOf(
                    SparklineView.Series(
                        color = th.accent,
                        values = history.map { it.npuPct?.toFloat() },
                        strokeDp = 2.0f,
                        fill = true
                    ),
                    SparklineView.Series(
                        color = th.secondary,
                        values = history.map { it.hmxPct?.toFloat() },
                        strokeDp = 1.0f
                    ),
                    SparklineView.Series(
                        color = th.tertiary,
                        values = history.map { it.hvxPct?.toFloat() },
                        strokeDp = 1.0f
                    )
                ),
                yMax = 100f,
                gridColor = th.grid
            )

            // 系统占用曲线
            sparkSys?.setData(
                listOf(
                    SparklineView.Series(th.warn, history.map { it.cpuPct }),
                    SparklineView.Series(th.secondary, history.map { it.gpuPct }),
                    SparklineView.Series(th.tertiary, history.map { it.memPct })
                ),
                yMax = 100f,
                gridColor = th.grid
            )

            // 温度曲线
            val tempMax = history.flatMap { listOfNotNull(it.socTempC, it.battTempC) }.maxOrNull() ?: 50f
            sparkTemp?.setData(
                listOf(
                    SparklineView.Series(th.warn, history.map { it.socTempC }),
                    SparklineView.Series(th.tertiary, history.map { it.battTempC })
                ),
                yMax = max(50f, ceil(tempMax / 10f) * 10f + 5f),
                gridColor = th.grid
            )

            tvRow1?.text = "HMX ${npu.hmxPct ?: "—"}  HVX ${npu.hvxPct ?: "—"}"
            tvRow2?.text = "Q6 ${npu.q6Kcps ?: "—"} · ${npu.clkKhz?.let { "${it / 1000}M" } ?: "—"}"
            val sys = state.sys
            tvRow3?.text = "CPU ${sys.cpuPct?.let { String.format("%.0f", it) } ?: "—"}  GPU ${sys.gpuPct?.let { String.format("%.0f", it) } ?: "—"}"
            tvRow4?.text = "内存 ${sys.memPct?.let { String.format("%.0f%%", it) } ?: "—"}"
            tvRow5?.text = "SoC ${sys.socTempC?.let { String.format("%.0f°", it) } ?: "—"} 电池 ${sys.batteryTempC?.let { String.format("%.0f°", it) } ?: "—"}"

            val err = state.error
            tvMsg?.visibility = if (err == null) View.GONE else View.VISIBLE
            tvMsg?.text = err?.take(26) ?: ""
            c.requestLayout()
        }
    }

    private class DragListener(private val ctx: Context) : View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var touchX = 0f
        private var touchY = 0f

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val c = OverlayManager.card ?: return false
            val lp = c.layoutParams as? WindowManager.LayoutParams ?: return false
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchX = e.rawX
                    touchY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - touchX).toInt()
                    val dy = (e.rawY - touchY).toInt()
                    val dm = ctx.resources.displayMetrics
                    val winW = if (lp.width > 0) lp.width else OverlayManager.dp(ctx, 100)
                    lp.x = (startX + dx).coerceIn(
                        -(winW - OverlayManager.dp(ctx, 24)),
                        dm.widthPixels - winW
                    )
                    lp.y = (startY + dy).coerceIn(0, dm.heightPixels - OverlayManager.dp(ctx, 80))
                    try {
                        OverlayManager.wm?.updateViewLayout(c, lp)
                    } catch (_: Throwable) {
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    Prefs(ctx).overlayX = lp.x
                    Prefs(ctx).overlayY = lp.y
                    return true
                }
            }
            return false
        }
    }
}
