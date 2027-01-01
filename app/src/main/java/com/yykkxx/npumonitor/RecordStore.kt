package com.yykkxx.npumonitor

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 详细记录存储（二级页面「详细记录」的数据源）。
 *
 *  - 内存环形队列：最多 [MAX_ROWS] 条，最新在末尾；
 *  - 内部存储 CSV 追加文件 `filesDir/npu_records.csv`：进程被杀/重启后仍能载入最近记录；
 *  - 由 [MonitorRepository.onSample] 调用，而采样运行在前台服务里，
 *    因此 App 退到后台、锁屏时也会持续记录（不依赖界面是否可见）。
 */
object RecordStore {

    const val MAX_ROWS = 2000
    private const val FILE_NAME = "npu_records.csv"
    private const val FILE_MAX_BYTES = 2L * 1024 * 1024
    private const val FLUSH_EVERY = 20

    /** 一条详细记录：时间、通道与当时的完整采样点。 */
    data class Row(val ts: Long, val backend: String, val point: HistoryPoint)

    private val rows = ArrayDeque<Row>()
    private val lock = Any()
    private var appContext: Context? = null
    private var writer: BufferedWriter? = null
    private var pending = 0
    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** 在 Application.onCreate 调用：载入上次文件尾部的记录。 */
    fun init(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            val ctx = context.applicationContext
            appContext = ctx
            loadTailLocked(File(ctx.filesDir, FILE_NAME))
        }
    }

    /** 追加一条记录（Service 采样线程调用，后台也会执行）。 */
    fun add(backend: String, point: HistoryPoint) {
        synchronized(lock) {
            val row = Row(point.ts, backend, point)
            rows.addLast(row)
            while (rows.size > MAX_ROWS) rows.removeFirst()
            val ctx = appContext ?: return
            try {
                var w = writer
                if (w == null) {
                    w = openWriterLocked(ctx)
                    writer = w
                }
                if (w != null) {
                    w.write(toLine(row))
                    pending++
                    if (pending >= FLUSH_EVERY) {
                        w.flush()
                        pending = 0
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun snapshot(): List<Row> = synchronized(lock) { rows.toList() }

    fun clear() {
        synchronized(lock) {
            rows.clear()
        }
    }

    /** 关闭文件句柄（Service 销毁时调用）。 */
    fun close() {
        synchronized(lock) {
            try {
                writer?.flush()
                writer?.close()
            } catch (_: Throwable) {
            }
            writer = null
            pending = 0
        }
    }

    // ------------------------------------------------------------------
    // 文件读写
    // ------------------------------------------------------------------

    private fun headerLine(): String =
        "time,ts,backend,npu_pct,hmx_pct,hvx_pct,q6_kcps,cpu_pct,gpu_pct,gpu_mhz,mem_pct,mem_used_mb," +
            "soc_temp_c,batt_temp_c,cdsp_khz,hmx_clk_khz,hmx_power,lpm_count,app_cpu_pct,app_mem_mb"

    private fun toLine(r: Row): String {
        val p = r.point
        return buildString {
            append(timeFmt.format(Date(r.ts))).append(',')
            append(r.ts).append(',')
            append(r.backend).append(',')
            append(p.npuPct ?: "").append(',')
            append(p.hmxPct ?: "").append(',')
            append(p.hvxPct ?: "").append(',')
            append(p.q6Kcps ?: "").append(',')
            append(fmt1(p.cpuPct)).append(',')
            append(fmt1(p.gpuPct)).append(',')
            append(p.gpuMhz ?: "").append(',')
            append(fmt1(p.memPct)).append(',')
            append(p.memUsedMb ?: "").append(',')
            append(fmt1(p.socTempC)).append(',')
            append(fmt1(p.battTempC)).append(',')
            append(p.cdspKhz ?: "").append(',')
            append(p.hmxClkHz ?: "").append(',')
            append(p.hmxPower ?: "").append(',')
            append(p.lpmCount ?: "").append(',')
            append(fmt2(p.appCpuPct)).append(',')
            append(fmt2(p.appMemMb))
            append('\n')
        }
    }

    private fun fmt1(v: Float?): String =
        if (v == null) "" else String.format(Locale.US, "%.1f", v)

    private fun fmt2(v: Float?): String =
        if (v == null) "" else String.format(Locale.US, "%.2f", v)

    private fun openWriterLocked(ctx: Context): BufferedWriter? {
        return try {
            val f = File(ctx.filesDir, FILE_NAME)
            if (f.exists() && f.length() > FILE_MAX_BYTES) {
                val old = File(ctx.filesDir, "$FILE_NAME.1")
                if (old.exists()) old.delete()
                f.renameTo(old)
            }
            val isNew = !f.exists() || f.length() == 0L
            val w = BufferedWriter(OutputStreamWriter(FileOutputStream(f, true), Charsets.UTF_8))
            if (isNew) {
                w.write(headerLine())
                w.write("\n")
                w.flush()
            }
            w
        } catch (_: Throwable) {
            null
        }
    }

    /** 从文件尾部载入最近记录（最多 MAX_ROWS 条）。 */
    private fun loadTailLocked(f: File) {
        if (!f.exists()) return
        try {
            val all = f.readLines()
            // 第一行是表头
            val data = all.drop(1).filter { it.isNotBlank() }
            val tail = data.takeLast(MAX_ROWS)
            rows.clear()
            for (line in tail) {
                val c = line.split(',')
                if (c.size < 3) continue
                val ts = c.getOrNull(1)?.toLongOrNull() ?: continue
                val backend = c[2]
                val p = HistoryPoint(
                    ts = ts,
                    npuPct = c.getOrNull(3)?.toIntOrNull(),
                    hmxPct = c.getOrNull(4)?.toIntOrNull(),
                    hvxPct = c.getOrNull(5)?.toIntOrNull(),
                    q6Kcps = c.getOrNull(6)?.toIntOrNull(),
                    cpuPct = c.getOrNull(7)?.toFloatOrNull(),
                    gpuPct = c.getOrNull(8)?.toFloatOrNull(),
                    gpuMhz = c.getOrNull(9)?.toIntOrNull(),
                    memPct = c.getOrNull(10)?.toFloatOrNull(),
                    memUsedMb = c.getOrNull(11)?.toIntOrNull(),
                    socTempC = c.getOrNull(12)?.toFloatOrNull(),
                    battTempC = c.getOrNull(13)?.toFloatOrNull(),
                    cdspKhz = c.getOrNull(14)?.toIntOrNull(),
                    hmxClkHz = c.getOrNull(15)?.toIntOrNull(),
                    hmxPower = c.getOrNull(16)?.takeIf { it.isNotBlank() },
                    lpmCount = c.getOrNull(17)?.toIntOrNull(),
                    appCpuPct = c.getOrNull(18)?.toFloatOrNull(),
                    appMemMb = c.getOrNull(19)?.toFloatOrNull()
                )
                rows.addLast(Row(ts, backend, p))
            }
        } catch (_: Throwable) {
        }
    }

    /** 把记录列表导出为 CSV（UTF-8 BOM，Excel/WPS 可直接打开）。 */
    fun buildCsv(list: List<Row>): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append(headerLine()).append("\r\n")
        for (r in list) {
            sb.append(toLine(r).replace("\n", "\r\n"))
        }
        return sb.toString()
    }
}
