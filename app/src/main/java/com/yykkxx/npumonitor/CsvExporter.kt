package com.yykkxx.npumonitor

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把历史采样导出为 CSV（UTF-8 带 BOM，Excel / WPS 可直接打开）。
 * 列包含：NPU、CPU 整机与各核心、GPU、内存、温度、本应用占用等。
 */
object CsvExporter {

    private fun f1(v: Float?): String =
        if (v == null) "" else String.format(Locale.US, "%.2f", v)

    private fun f2(v: Float?): String =
        if (v == null) "" else String.format(Locale.US, "%.2f", v)

    fun buildCsv(history: List<HistoryPoint>): String {
        val maxCores = maxOf(8, history.maxOfOrNull { maxOf(it.corePct.size, it.coreFreqMhz.size) } ?: 0)
        val header = StringBuilder()
        header.append(
            "time,npu_pct,hmx_pct,hvx_pct,q6_kcps,cdsp_mhz,hmx_clk_mhz,hmx_power,lpm_count," +
                "cpu_pct,gpu_pct,gpu_mhz,mem_pct,mem_used_mb,mem_total_mb,soc_temp_c,batt_temp_c," +
                "app_cpu_pct,app_mem_mb"
        )
        for (i in 0 until maxCores) header.append(",core${i}_pct")
        for (i in 0 until maxCores) header.append(",core${i}_mhz")

        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append(header).append("\r\n")

        for (p in history) {
            val row = ArrayList<String>(20 + maxCores * 2)
            row.add(fmt.format(Date(p.ts)))
            row.add(p.npuPct?.toString() ?: "")
            row.add(p.hmxPct?.toString() ?: "")
            row.add(p.hvxPct?.toString() ?: "")
            row.add(p.q6Kcps?.toString() ?: "")
            row.add(p.cdspKhz?.let { (it / 1000).toString() } ?: "")
            row.add(p.hmxClkHz?.let { (it / 1000).toString() } ?: "")
            row.add(p.hmxPower ?: "")
            row.add(p.lpmCount?.toString() ?: "")
            row.add(f1(p.cpuPct))
            row.add(f1(p.gpuPct))
            row.add(p.gpuMhz?.toString() ?: "")
            row.add(f1(p.memPct))
            row.add(p.memUsedMb?.toString() ?: "")
            row.add(p.memTotalMb?.toString() ?: "")
            row.add(f1(p.socTempC))
            row.add(f1(p.battTempC))
            row.add(f2(p.appCpuPct))
            row.add(f2(p.appMemMb))
            for (i in 0 until maxCores) {
                row.add(f1(p.corePct.getOrNull(i)))
            }
            for (i in 0 until maxCores) {
                row.add(p.coreFreqMhz.getOrNull(i)?.toString() ?: "")
            }
            sb.append(row.joinToString(",")).append("\r\n")
        }
        return sb.toString()
    }
}
