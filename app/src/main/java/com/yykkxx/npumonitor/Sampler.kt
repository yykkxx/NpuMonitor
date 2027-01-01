package com.yykkxx.npumonitor

import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * 采样脚本拼装与解析。
 *
 * 核心数据源（与内核 drivers/soc/qcom/sysmon_subsystem_stats.c 对应）：
 *   <debugfs>/sysmon_subsystem_stats/master_cdsp_stats
 * 输出示例（节选）：
 *   HMX Power state: ON
 *   HMX Clock(KHz): 1000
 *   Current core clock(KHz) = 614
 *   Average Q6 load in KCPS = 5321
 *   HMX utilization in percentage = 12
 *   HVX utilization in percentage = 37
 *
 * 注意：debugfs 挂载点在部分 ROM 上可能不是 /sys/kernel/debug，
 * 因此先读 /proc/mounts 定位 fstype=debugfs 的挂载点，失败再回退默认路径。
 */
object Sampler {

    private var prevCpuTotal = -1L
    private var prevCpuIdle = -1L
    private val prevCoreStats = HashMap<Int, Pair<Long, Long>>()

    /** 温度降频采样时，复用上一轮热区数据，保证温度曲线连续。 */
    @Volatile
    private var lastTemps: List<Pair<String, Float>> = emptyList()

    @Synchronized
    fun resetCpu() {
        prevCpuTotal = -1L
        prevCpuIdle = -1L
        prevCoreStats.clear()
    }

    /** 找到 debugfs 的实际挂载点。 */
    fun findDebugfs(): String {
        try {
            File("/proc/mounts").bufferedReader().use { br ->
                while (true) {
                    val line = br.readLine() ?: break
                    val parts = line.split(' ')
                    if (parts.size >= 3 && parts[2] == "debugfs") {
                        return unescapeMount(parts[1])
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return "/sys/kernel/debug"
    }

    private fun unescapeMount(s: String): String {
        return s.replace("\\040", " ")
            .replace("\\011", "\t")
            .replace("\\012", "\n")
            .replace("\\134", "\\")
    }

    private fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /**
     * 单次采样脚本主体（debugfs 段）。includeTherm=false 时省略温度段（降频采样用）。
     *
     * 全程只用 shell 内建（read / echo / [ ]），不再 fork `cat`、`head` 等外部进程：
     * 0.1s 高频采样时每轮原本要 fork 15~20 个 cat，温度轮甚至 40~80 个，
     * 会造成“采几个点停一下”的周期性停顿；改用内建 read 后每轮只剩 sleep 一个 fork，
     * 节拍稳定在 ~100ms。
     */
    private fun sampleBody(includeTherm: Boolean = true): String {
        val debugfs = findDebugfs()
        val npuQ = shQuote("$debugfs/sysmon_subsystem_stats/master_cdsp_stats")
        val thermPart = if (includeTherm) {
            """
            echo '@@THERM@@'
            for z in /sys/class/thermal/thermal_zone*; do
              [ -r "${'$'}z/type" ] || continue
              [ -r "${'$'}z/temp" ] || continue
              IFS= read -r t < "${'$'}z/type"
              IFS= read -r v < "${'$'}z/temp"
              echo "${'$'}t=${'$'}v"
            done 2>/dev/null
            echo '@@END@@'
        """.trimIndent()
        } else {
            "            echo '@@END@@'"
        }
        return """
            echo '@@NPU@@'
            if [ -r $npuQ ]; then
              while IFS= read -r l; do echo "${'$'}l"; done < $npuQ
            fi
            echo '@@CPU@@'
            while IFS= read -r l; do echo "${'$'}l"; done < /proc/stat
            echo '@@MEM@@'
            m=0
            while IFS= read -r l; do
              echo "${'$'}l"
              m=$((m + 1))
              [ "${'$'}m" -ge 5 ] && break
            done < /proc/meminfo
            echo '@@FREQ@@'
            for c in /sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq; do
              [ -r "${'$'}c" ] || continue
              IFS= read -r v < "${'$'}c" && echo "${'$'}c=${'$'}v"
            done
            echo '@@GPU@@'
            g=""
            [ -r /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage ] && IFS= read -r g < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage
            echo "${'$'}g"
            echo '@@GPUFREQ@@'
            g=""
            [ -r /sys/class/kgsl/kgsl-3d0/gpuclk ] && IFS= read -r g < /sys/class/kgsl/kgsl-3d0/gpuclk
            echo "${'$'}g"
            echo '@@BATT@@'
            g=""
            [ -r /sys/class/power_supply/battery/temp ] && IFS= read -r g < /sys/class/power_supply/battery/temp
            echo "${'$'}g"
$thermPart
        """.trimIndent()
    }

    /** 一次 shell 调用批量读取所有指标（逐次采样模式的回退路径）。 */
    fun buildScript(): String = sampleBody()

    /**
     * 常驻读取脚本：只启动一次 su / Shizuku/Sui 远程 shell，
     * 在设备端循环采样并推送数据块。温度段每 thermEvery 轮读取一次（同样用内建 read），
     * 每轮只 fork 一次 sleep，0.1s 采样节拍稳定。
     */
    fun buildLoopScript(intervalSec: String, thermEvery: Int = 10): String {
        val fast = sampleBody(includeTherm = false)
        val slow = """
            echo '@@THERM@@'
            for z in /sys/class/thermal/thermal_zone*; do
              [ -r "${'$'}z/type" ] || continue
              [ -r "${'$'}z/temp" ] || continue
              IFS= read -r t < "${'$'}z/type"
              IFS= read -r v < "${'$'}z/temp"
              echo "${'$'}t=${'$'}v"
            done 2>/dev/null
        """.trimIndent()
        return """
            N=0
            while true; do
              N=$((N + 1))
              echo '@@BEGIN@@'
$fast
              if [ $((N % $thermEvery)) -eq 0 ]; then
$slow
              fi
              echo '@@SAMPLE_END@@'
              sleep '$intervalSec'
            done
        """.trimIndent()
    }

    private fun sections(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, StringBuilder>()
        var current: String? = null
        for (line in raw.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("@@") && t.endsWith("@@") && t.length > 4) {
                current = t.substring(2, t.length - 2)
                map[current] = StringBuilder()
            } else {
                current?.let { map[it]?.appendLine(line) }
            }
        }
        return map.mapValues { it.value.toString() }
    }

    private fun firstInt(regex: Regex, text: String): Int? =
        regex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()

    @Synchronized
    fun parse(raw: String): Sample {
        val sec = sections(raw)
        val npu = parseNpu(sec["NPU"] ?: "")
        val sys = parseSys(
            cpu = sec["CPU"] ?: "",
            freq = sec["FREQ"] ?: "",
            mem = sec["MEM"] ?: "",
            gpu = sec["GPU"] ?: "",
            gpuFreq = sec["GPUFREQ"] ?: "",
            batt = sec["BATT"] ?: "",
            therm = sec["THERM"] ?: ""
        )
        return Sample(npu, sys)
    }

    private fun parseNpu(body: String): NpuMetrics {
        if (body.isBlank()) {
            return NpuMetrics(error = "未读到 master_cdsp_stats（节点不存在或当前通道无权限）")
        }
        val hmx = firstInt(Regex("HMX utilization in percentage\\s*=\\s*(\\d+)"), body)
        val hvx = firstInt(Regex("HVX utilization in percentage\\s*=\\s*(\\d+)"), body)
        if (hmx == null || hvx == null) {
            return NpuMetrics(error = "节点无 HMX/HVX 利用率字段（sysmon 模块未启用或内核不支持）")
        }
        val q6 = firstInt(Regex("Average Q6 load in KCPS\\s*=\\s*(\\d+)"), body)
        val clk = firstInt(Regex("Current core clock\\(KHz\\)\\s*[=:]\\s*(\\d+)"), body)
            ?: firstInt(Regex("Core clock\\(KHz\\)\\s*[:=]\\s*(\\d+)"), body)
        val hmxClk = firstInt(Regex("HMX Clock\\(KHz\\)\\s*[:=]\\s*(\\d+)"), body)
        val power = Regex("HMX Power state\\s*:\\s*(\\w+)").find(body)?.groupValues?.getOrNull(1)
        val count = firstInt(Regex("LPM stats:[\\s\\S]*?Count\\s*=\\s*(\\d+)"), body)
            ?: firstInt(Regex("Count\\s*=\\s*(\\d+)"), body)

        return NpuMetrics(
            hmxPct = hmx,
            hvxPct = hvx,
            q6Kcps = q6,
            clkKhz = clk,
            hmxClkKhz = hmxClk,
            hmxPower = power,
            lpmCount = count
        )
    }

    private fun parseSys(
        cpu: String,
        freq: String,
        mem: String,
        gpu: String,
        gpuFreq: String,
        batt: String,
        therm: String
    ): SysMetrics {
        // ---- CPU（/proc/stat 整机 + 各核心两次采样差分）----
        var cpuPct: Float? = null
        val corePctMap = HashMap<Int, Float?>()
        val cpuLines = cpu.lineSequence().filter { it.startsWith("cpu") }.toList()
        val cpuLine = cpuLines.firstOrNull { it.startsWith("cpu ") }
        if (cpuLine != null) {
            val f = cpuLine.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
            if (f.size >= 4) {
                val idle = f[3] + (f.getOrNull(4) ?: 0L)
                val total = f.take(8).sum()
                if (prevCpuTotal >= 0 && total > prevCpuTotal) {
                    val dTotal = total - prevCpuTotal
                    val dIdle = idle - prevCpuIdle
                    cpuPct = (100f * (1f - dIdle.toFloat() / dTotal.toFloat())).coerceIn(0f, 100f)
                }
                prevCpuTotal = total
                prevCpuIdle = idle
            }
        }
        val coreRegex = Regex("^cpu(\\d+)\\s+(.+)$")
        for (line in cpuLines) {
            val m = coreRegex.matchEntire(line.trim()) ?: continue
            val idx = m.groupValues[1].toIntOrNull() ?: continue
            val f = m.groupValues[2].trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
            if (f.size < 4) continue
            val idle = f[3] + (f.getOrNull(4) ?: 0L)
            val total = f.take(8).sum()
            val prev = prevCoreStats[idx]
            if (prev != null && total > prev.first) {
                val dTotal = total - prev.first
                val dIdle = idle - prev.second
                corePctMap[idx] = (100f * (1f - dIdle.toFloat() / dTotal.toFloat())).coerceIn(0f, 100f)
            } else {
                corePctMap[idx] = null
            }
            prevCoreStats[idx] = Pair(total, idle)
        }

        // ---- 各核心当前频率（kHz -> MHz）----
        val freqMap = HashMap<Int, Int>()
        val freqRegex = Regex("cpu(\\d+)/cpufreq/scaling_cur_freq=(\\d+)")
        for (line in freq.lines()) {
            val m = freqRegex.find(line) ?: continue
            val idx = m.groupValues[1].toIntOrNull() ?: continue
            val khz = m.groupValues[2].toLongOrNull() ?: continue
            if (khz > 0) freqMap[idx] = (khz / 1000).toInt()
        }
        val coreIndices = (corePctMap.keys + freqMap.keys).toSortedSet()
        val cores = coreIndices.map { idx ->
            CoreCpu(index = idx, pct = corePctMap[idx], freqMhz = freqMap[idx])
        }

        // ---- 内存 ----
        var memPct: Float? = null
        var usedMb: Int? = null
        var totalMb: Int? = null
        val totalKb = Regex("MemTotal:\\s+(\\d+)").find(mem)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val availKb = Regex("MemAvailable:\\s+(\\d+)").find(mem)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (totalKb != null && availKb != null && totalKb > 0) {
            val usedKb = totalKb - availKb
            totalMb = (totalKb / 1024).toInt()
            usedMb = (usedKb / 1024).toInt()
            memPct = (100f * usedKb / totalKb.toFloat()).coerceIn(0f, 100f)
        }

        // ---- GPU 占用与频率 ----
        val gpuPct = Regex("([0-9]+(?:\\.[0-9]+)?)").find(gpu)?.groupValues?.getOrNull(1)
            ?.toFloatOrNull()?.coerceIn(0f, 100f)
        val gpuClkRaw = Regex("([0-9]+)").find(gpuFreq)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val gpuMhz = gpuClkRaw?.let { v ->
            when {
                v > 10_000_000L -> (v / 1_000_000L).toInt()   // Hz
                v > 10_000L -> (v / 1_000L).toInt()           // kHz
                else -> v.toInt()                              // MHz
            }
        }

        // ---- 电池温度（单位：0.1℃）----
        val battRaw = Regex("(-?[0-9]+(?:\\.[0-9]+)?)").find(batt)?.groupValues?.getOrNull(1)
            ?.toFloatOrNull()
        val battC = battRaw?.let { v ->
            if (abs(v) > 150f) v / 10f else v
        }?.takeIf { it > -40f && it < 120f }

        // ---- 热区（守护进程降频采样时复用上一轮数据）----
        val parsedTemps = ArrayList<Pair<String, Float>>()
        for (line in therm.lineSequence()) {
            val idx = line.lastIndexOf('=')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim()
            val rawVal = line.substring(idx + 1).trim().toFloatOrNull() ?: continue
            val c = if (abs(rawVal) > 1000f) rawVal / 1000f else rawVal
            if (c > 0f && c < 150f) parsedTemps.add(name to c)
        }
        val temps = if (parsedTemps.isEmpty() && therm.isBlank()) {
            lastTemps
        } else {
            parsedTemps.also { lastTemps = it }
        }
        val socTemps = temps.filterNot {
            val n = it.first.lowercase()
            n.contains("batt") || n.contains("charg") || n.contains("usb") || n.contains("pmic")
        }
        val socMax = socTemps.maxOfOrNull { it.second }

        return SysMetrics(
            cpuPct = cpuPct,
            gpuPct = gpuPct,
            gpuMhz = gpuMhz,
            cores = cores,
            memPct = memPct,
            memUsedMb = usedMb,
            memTotalMb = totalMb,
            socTempC = socMax,
            batteryTempC = battC,
            tempList = temps
        )
    }
}
