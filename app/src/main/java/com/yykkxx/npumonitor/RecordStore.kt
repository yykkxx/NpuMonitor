package com.yykkxx.npumonitor

import android.content.Context
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 详细记录存储（二级页面「详细记录」与全量导出的数据源）。
 *
 *  - 持久化：按天写入内部存储 `filesDir/records/npu_records_YYYYMMDD.csv`，**只追加、不轮转、不删除**，
 *    因此从首次运行起的全部历史都会保留；同时兼容旧版单文件 `filesDir/npu_records.csv`（含 `.1` 备份）。
 *  - 内存：只保留最近 [MAX_ROWS] 条供二级页面展示；导出时直接流式读取全部历史文件（不受 2000 条限制）。
 *  - 由 [MonitorRepository.onSample] 调用，而采样运行在前台服务里，因此 App 在后台/锁屏时也会持续记录。
 */
object RecordStore {

    /** 内存/二级页面展示的条数上限（仅影响界面列表，不影响持久化与导出）。 */
    const val MAX_ROWS = 2000

    private const val DIR_NAME = "records"
    private const val FILE_PREFIX = "npu_records_"
    private const val LEGACY_FILE = "npu_records.csv"
    private const val FLUSH_EVERY = 20
    private val CRLF = "\r\n".toByteArray(Charsets.UTF_8)

    /** 一条详细记录：时间、通道与当时的完整采样点。 */
    data class Row(val ts: Long, val backend: String, val point: HistoryPoint)

    private val rows = ArrayDeque<Row>()
    private val lock = Any()
    private var appContext: Context? = null
    private var writer: BufferedWriter? = null
    private var writerDay: String? = null
    private var pending = 0
    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    /** 在 Application.onCreate 调用：载入最近记录到内存（界面展示用）。 */
    fun init(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            val ctx = context.applicationContext
            appContext = ctx
            try {
                val files = allRecordFiles(ctx)
                val collected = ArrayList<String>()
                for (i in files.indices.reversed()) {
                    if (collected.size >= MAX_ROWS) break
                    val need = MAX_ROWS - collected.size
                    val tail = readTailLines(files[i], need)
                    if (tail.isNotEmpty()) collected.addAll(0, tail)
                }
                rows.clear()
                val start = (collected.size - MAX_ROWS).coerceAtLeast(0)
                for (i in start until collected.size) {
                    parseLine(collected[i])?.let { rows.addLast(it) }
                }
            } catch (_: Throwable) {
            }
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
                val day = dayFmt.format(Date(point.ts))
                var w = writer
                if (w == null || writerDay != day) {
                    closeWriterLocked()
                    val dir = File(ctx.filesDir, DIR_NAME)
                    if (!dir.exists()) dir.mkdirs()
                    val f = File(dir, "$FILE_PREFIX$day.csv")
                    val isNew = !f.exists() || f.length() == 0L
                    val nw = BufferedWriter(OutputStreamWriter(FileOutputStream(f, true), Charsets.UTF_8))
                    if (isNew) {
                        nw.write(headerLine())
                        nw.write("\n")
                        nw.flush()
                    }
                    writer = nw
                    writerDay = day
                    w = nw
                }
                w.write(toLine(row))
                pending++
                if (pending >= FLUSH_EVERY) {
                    w.flush()
                    pending = 0
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** 内存中的最近记录（二级页面列表用）。 */
    fun snapshot(): List<Row> = synchronized(lock) { rows.toList() }

    fun clear() {
        synchronized(lock) {
            rows.clear()
        }
    }

    /** 关闭文件句柄（Service 销毁时调用）。 */
    fun close() {
        synchronized(lock) {
            closeWriterLocked()
        }
    }

    private fun closeWriterLocked() {
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Throwable) {
        }
        writer = null
        writerDay = null
        pending = 0
    }

    // ------------------------------------------------------------------
    // 文件列表与全量导出
    // ------------------------------------------------------------------

    /** 全部历史文件（旧 → 新）：旧版单文件在前，之后按日期排序。 */
    private fun allRecordFiles(ctx: Context): List<File> {
        val list = ArrayList<File>()
        val legacyOld = File(ctx.filesDir, "$LEGACY_FILE.1")
        val legacy = File(ctx.filesDir, LEGACY_FILE)
        if (legacyOld.exists() && legacyOld.length() > 0) list.add(legacyOld)
        if (legacy.exists() && legacy.length() > 0) list.add(legacy)
        val dir = File(ctx.filesDir, DIR_NAME)
        val dayFiles = dir.listFiles { f ->
            f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".csv")
        } ?: emptyArray()
        list.addAll(dayFiles.sortedBy { it.name })
        return list
    }

    /** 全部历史文件总字节数（二级页面显示用）。 */
    fun totalBytes(context: Context): Long {
        return try {
            allRecordFiles(context.applicationContext).sumOf { it.length() }
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * 把**从首次运行起的全部历史记录**流式导出为 UTF-8 BOM 的 CSV（不受内存 2000 条限制）。
     * 返回导出的数据行数。耗时操作，请在 IO 线程调用。
     */
    fun exportAllTo(context: Context, out: OutputStream): Int {
        val ctx = context.applicationContext
        val files = allRecordFiles(ctx)
        val bo = BufferedOutputStream(out, 64 * 1024)
        var count = 0
        bo.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        bo.write((headerLine() + "\r\n").toByteArray(Charsets.UTF_8))
        for (f in files) {
            try {
                BufferedReader(InputStreamReader(FileInputStream(f), Charsets.UTF_8)).use { br ->
                    var first = true
                    while (true) {
                        val line = br.readLine() ?: break
                        val t = line.trim()
                        if (t.isEmpty()) continue
                        if (first) {
                            first = false
                            if (t.startsWith("time,")) continue
                        }
                        bo.write(t.toByteArray(Charsets.UTF_8))
                        bo.write(CRLF)
                        count++
                    }
                }
            } catch (_: Throwable) {
            }
        }
        bo.flush()
        return count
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

    private fun parseLine(line: String): Row? {
        if (line.isBlank() || line.startsWith("time,")) return null
        val c = line.split(',')
        if (c.size < 3) return null
        val ts = c.getOrNull(1)?.trim()?.toLongOrNull() ?: return null
        val backend = c[2].trim()
        val p = HistoryPoint(
            ts = ts,
            npuPct = c.getOrNull(3)?.trim()?.toIntOrNull(),
            hmxPct = c.getOrNull(4)?.trim()?.toIntOrNull(),
            hvxPct = c.getOrNull(5)?.trim()?.toIntOrNull(),
            q6Kcps = c.getOrNull(6)?.trim()?.toIntOrNull(),
            cpuPct = c.getOrNull(7)?.trim()?.toFloatOrNull(),
            gpuPct = c.getOrNull(8)?.trim()?.toFloatOrNull(),
            gpuMhz = c.getOrNull(9)?.trim()?.toIntOrNull(),
            memPct = c.getOrNull(10)?.trim()?.toFloatOrNull(),
            memUsedMb = c.getOrNull(11)?.trim()?.toIntOrNull(),
            socTempC = c.getOrNull(12)?.trim()?.toFloatOrNull(),
            battTempC = c.getOrNull(13)?.trim()?.toFloatOrNull(),
            cdspKhz = c.getOrNull(14)?.trim()?.toIntOrNull(),
            hmxClkHz = c.getOrNull(15)?.trim()?.toIntOrNull(),
            hmxPower = c.getOrNull(16)?.trim()?.takeIf { it.isNotEmpty() },
            lpmCount = c.getOrNull(17)?.trim()?.toIntOrNull(),
            appCpuPct = c.getOrNull(18)?.trim()?.toFloatOrNull(),
            appMemMb = c.getOrNull(19)?.trim()?.toFloatOrNull()
        )
        return Row(ts, backend, p)
    }

    /** 读取文件尾部最多 [maxLines] 条非空行（从末尾按块倒读，避免整文件载入内存）。 */
    private fun readTailLines(f: File, maxLines: Int): List<String> {
        if (maxLines <= 0 || !f.exists() || f.length() == 0L) return emptyList()
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val len = raf.length()
                var pos = len
                var data = ByteArray(0)
                while (pos > 0) {
                    val newlines = data.count { it == '\n'.code.toByte() }
                    if (newlines > maxLines + 1) break
                    val step = minOf(64L * 1024L, pos)
                    pos -= step
                    val chunk = ByteArray(step.toInt())
                    raf.seek(pos)
                    raf.readFully(chunk)
                    data = if (data.isEmpty()) chunk else chunk + data
                }
                val text = String(data, Charsets.UTF_8)
                val parts = text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
                val drop = if (pos > 0) 1 else 0
                val start = minOf(drop, parts.size)
                parts.subList(start, parts.size).takeLast(maxLines)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 把记录列表导出为 CSV 字符串（UTF-8 BOM，供单测与内存导出使用）。 */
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
