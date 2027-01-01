package com.yykkxx.npumonitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 进程内单一状态源：Service 写入，Activity 与悬浮窗读取。
 */
object MonitorRepository {

    private val _state = MutableStateFlow(MonitorState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    /** 图表与内存历史只保留最近 2 分钟（滑动窗口），旧点自动移出。 */
    private const val WINDOW_MS = 120_000L
    private const val MAX_HISTORY = 1500

    @Synchronized
    fun onSample(backend: String, sample: Sample) {
        val old = _state.value
        val now = System.currentTimeMillis()
        val point = HistoryPoint(
            ts = now,
            npuPct = sample.npu.utilPct,
            hmxPct = sample.npu.hmxPct,
            hvxPct = sample.npu.hvxPct,
            q6Kcps = sample.npu.q6Kcps,
            cpuPct = sample.sys.cpuPct,
            gpuPct = sample.sys.gpuPct,
            memPct = sample.sys.memPct,
            memUsedMb = sample.sys.memUsedMb,
            memTotalMb = sample.sys.memTotalMb,
            socTempC = sample.sys.socTempC,
            battTempC = sample.sys.batteryTempC,
            cdspKhz = sample.npu.clkKhz,
            hmxClkHz = sample.npu.hmxClkKhz,
            hmxPower = sample.npu.hmxPower,
            lpmCount = sample.npu.lpmCount,
            gpuMhz = sample.sys.gpuMhz,
            corePct = sample.sys.cores.sortedBy { it.index }.mapNotNull { it.pct },
            coreFreqMhz = sample.sys.cores.sortedBy { it.index }.mapNotNull { it.freqMhz },
            appCpuPct = sample.appCpuPct,
            appMemMb = sample.appMemMb
        )
        // 以最新采样点时间为基准裁剪（而不是墙钟），避免采样暂停时窗口右边界漂移导致曲线重排
        val cutoff = point.ts - WINDOW_MS
        val newHistory = (old.history + point)
            .filter { it.ts >= cutoff }
            .takeLast(MAX_HISTORY)
        // 详细记录：落在 Service 采样线程里，后台/锁屏时也持续追加（内存 + CSV 文件）
        RecordStore.add(backend, point)
        _state.value = old.copy(
            running = true,
            backend = backend,
            error = sample.npu.error,
            npu = sample.npu,
            sys = sample.sys,
            updatedAt = now,
            history = newHistory,
            sampleCount = old.sampleCount + 1
        )
    }

    @Synchronized
    fun onError(backend: String?, message: String) {
        val old = _state.value
        _state.value = old.copy(
            backend = backend ?: old.backend,
            error = message,
            updatedAt = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun setRunning(running: Boolean, backend: String? = null) {
        val old = _state.value
        _state.value = old.copy(
            running = running,
            backend = backend ?: if (running) old.backend else null
        )
    }

    @Synchronized
    fun setCurrentInterval(ms: Long) {
        _state.value = _state.value.copy(currentIntervalMs = ms)
    }

    @Synchronized
    fun setOverlayVisible(visible: Boolean) {
        _state.value = _state.value.copy(overlayVisible = visible)
    }
}
