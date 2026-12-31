package com.yykkxx.npumonitor

/**
 * NPU（Hexagon HTP / CDSP）指标。
 * 数据来自 /sys/kernel/debug/sysmon_subsystem_stats/master_cdsp_stats（通过 root / Shizuku 读取）。
 */
data class NpuMetrics(
    val hmxPct: Int? = null,
    val hvxPct: Int? = null,
    val q6Kcps: Int? = null,
    val clkKhz: Int? = null,
    val hmxClkKhz: Int? = null,
    val hmxPower: String? = null,
    val lpmCount: Int? = null,
    val error: String? = null
) {
    /** NPU 利用率取 HMX（矩阵核）与 HVX（向量核）的较大值。 */
    val utilPct: Int?
        get() = if (hmxPct != null && hvxPct != null) maxOf(hmxPct, hvxPct).coerceIn(0, 100) else null

    val valid: Boolean get() = hmxPct != null && hvxPct != null
}

/** 单个 CPU 核心的采样。 */
data class CoreCpu(
    val index: Int,
    val pct: Float? = null,
    val freqMhz: Int? = null
)

/** 系统侧辅助指标。 */
data class SysMetrics(
    val cpuPct: Float? = null,
    val gpuPct: Float? = null,
    val gpuMhz: Int? = null,
    val cores: List<CoreCpu> = emptyList(),
    val memPct: Float? = null,
    val memUsedMb: Int? = null,
    val memTotalMb: Int? = null,
    val socTempC: Float? = null,
    val batteryTempC: Float? = null,
    val tempList: List<Pair<String, Float>> = emptyList()
)

/** 一次完整采样。 */
data class Sample(
    val npu: NpuMetrics = NpuMetrics(),
    val sys: SysMetrics = SysMetrics(),
    val appCpuPct: Float? = null,
    val appMemMb: Float? = null
)

/** 历史采样点（用于曲线图），最多保留 180 个点。 */
data class HistoryPoint(
    val ts: Long = 0L,
    val npuPct: Int? = null,
    val hmxPct: Int? = null,
    val hvxPct: Int? = null,
    val q6Kcps: Int? = null,
    val cpuPct: Float? = null,
    val gpuPct: Float? = null,
    val memPct: Float? = null,
    val memUsedMb: Int? = null,
    val memTotalMb: Int? = null,
    val socTempC: Float? = null,
    val battTempC: Float? = null,
    val cdspKhz: Int? = null,
    val hmxClkHz: Int? = null,
    val hmxPower: String? = null,
    val lpmCount: Int? = null,
    val gpuMhz: Int? = null,
    val corePct: List<Float> = emptyList(),
    val coreFreqMhz: List<Int> = emptyList(),
    val appCpuPct: Float? = null,
    val appMemMb: Float? = null
)

/** 供界面与悬浮窗观察的全局状态。 */
data class MonitorState(
    val running: Boolean = false,
    val backend: String? = null,       // root / shizuku
    val error: String? = null,
    val npu: NpuMetrics = NpuMetrics(),
    val sys: SysMetrics = SysMetrics(),
    val updatedAt: Long = 0L,
    val overlayVisible: Boolean = false,
    val history: List<HistoryPoint> = emptyList(),
    val sampleCount: Int = 0,
    val currentIntervalMs: Long = 0L
)
