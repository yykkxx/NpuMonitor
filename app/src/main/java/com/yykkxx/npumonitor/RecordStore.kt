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
 * 详细记录存储（二级页面「详细记录」、「记录管理」与全量导出的数据源）。
 *
 *  - 持久化：按天写入内部存储 `filesDir/records/npu_records_YYYYMMDD.csv`，**只追加、不轮转、不删除**
 *    （除非用户在记录管理里显式删除）；兼容旧版单文件 `filesDir/npu_records.csv`（含 `.1` 备份）。
 *  - 内存：只保留最近 [MAX_ROWS] 条供二级页面展示；导出时直接流式读取全部历史文件。
 *  - 会话（Session）：每次打开应用/开始记录算一次会话，记录起止时间与条数，存 `records/sessions.txt`。
 *  - 删除：支持「全部删除」与「删除 N 天前」，均由界面二次确认后调用。
 *  - 由 [MonitorRepository.onSample] 调用，采样在前台服务中运行，因此 App 后台/锁屏时也会持续记录。
 */
object RecordStore {

    /** 内存/二级页面展示的条数上限（仅影响界面列表，不影响持久化与导出）。 */
    const val MAX_ROWS = 2000

    /** 距上次会话最后一条记录小于该值视为同一会话（例如切后台又很快回来）。 */
    private const val SESSION_GAP_MS = 5_000L

    private const val DIR_NAME = "records"
    private const val FILE_PREFIX = "npu_records_"
    private const val LEGACY_FILE = "npu_records.csv"
    private const val SESSIONS_FILE = "sessions.txt"
    private const val FLUSH_EVERY = 20
    private val CRLF = "\r\n".toByteArray(Charsets.UTF_8)

    /** 一条详细记录：时间、通道与当时的完整采样点。 */
    data class Row(val ts: Long, val backend: String, val point: HistoryPoint)

    /** 一次记录会话（一次打开应用/开始记录 → 停止记录）。 */
    data class Session(val startTs: Long, val endTs: Long, val count: Int)

    private val rows = ArrayDeque<Row>()
    private val sessions = ArrayList<Session>()
    private val lock = Any()
    private var appContext: Context? = null
    private var writer: BufferedWriter? = null
    private var writerDay: String? = null
    private var pending = 0
    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    /** 在 Application.onCreate 调用：载入会话与最近记录，并开启一次新会话（如距上次已断开）。 */
    fun init(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            val ctx = context.applicationContext
            appContext = ctx
            try {
                sessions.clear()
                sessions.addAll(readSessionsIn(ctx.filesDir))
            } catch (_: Throwable) {
            }
            loadRowsLocked(ctx)
            beginSessionLocked(ctx)
        }
    }

    /**
     * 打开应用（或回到前台/服务启动）时调用：若距上次会话最后记录已超过 [SESSION_GAP_MS]，
     * 则开启新会话；否则视为同一段连续记录。
     */
    fun beginSession() {
        synchronized(lock) {
            val ctx = appContext ?: return
            beginSessionLocked(ctx)
        }
    }

    private fun beginSessionLocked(ctx: Context) {
        val now = System.currentTimeMillis()
        val last = sessions.lastOrNull()
        if (last != null && now - last.endTs < SESSION_GAP_MS) return
        sessions.add(Session(now, now, 0))
        try {
            writeSessionsLocked(ctx)
        } catch (_: Throwable) {
        }
    }

    /** 追加一条记录（Service 采样线程调用，后台也会执行）。 */
    fun add(backend: String, point: HistoryPoint) {
        synchronized(lock) {
            val row = Row(point.ts, backend, point)
            rows.addLast(row)
            while (rows.size > MAX_ROWS) rows.removeFirst()
            // 更新当前会话
            val last = sessions.lastOrNull()
            if (last != null && point.ts - last.endTs < SESSION_GAP_MS * 2) {
                sessions[sessions.size - 1] = last.copy(endTs = point.ts, count = last.count + 1)
            } else {
                sessions.add(Session(point.ts, point.ts, 1))
            }
            val ctx = appContext ?: return
            try {
                val day = dayFmt.format(Date(point.ts))
                var w = writer
                if (w == null || writerDay != day) {
                    closeWriterLocked()
                    val dir = recordsDir(ctx.filesDir)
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
                    writeSessionsLocked(ctx)
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** 内存中的最近记录（二级页面列表用）。 */
    fun snapshot(): List<Row> = synchronized(lock) { rows.toList() }

    /** 记录会话列表（旧 → 新）。 */
    fun sessionsSnapshot(): List<Session> = synchronized(lock) { sessions.toList() }

    fun clear() {
        synchronized(lock) {
            rows.clear()
        }
    }

    /** 关闭文件句柄（Service 销毁时调用）。 */
    fun close() {
        synchronized(lock) {
            val ctx = appContext
            if (ctx != null) {
                try {
                    writeSessionsLocked(ctx)
                } catch (_: Throwable) {
                }
            }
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

    private fun loadRowsLocked(ctx: Context) {
        try {
            val files = recordFilesIn(ctx.filesDir)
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

    private fun writeSessionsLocked(ctx: Context) {
        writeSessionsIn(ctx.filesDir, sessions)
    }

    // ------------------------------------------------------------------
    // 删除（界面二次确认后调用）
    // ------------------------------------------------------------------

    /** 全部删除：所有记录文件（含旧版 legacy 文件）与全部会话清空，并重新开启一个会话。 */
    fun deleteAll(context: Context): Boolean {
        val ctx = context.applicationContext
        synchronized(lock) {
            closeWriterLocked()
            val ok = try {
                deleteAllInDir(ctx.filesDir)
                true
            } catch (_: Throwable) {
                false
            }
            rows.clear()
            sessions.clear()
            val now = System.currentTimeMillis()
            sessions.add(Session(now, now, 0))
            try {
                writeSessionsLocked(ctx)
            } catch (_: Throwable) {
            }
            return ok
        }
    }

    /** 删除 [cutoffTs] 之前的全部记录与会话，返回删掉的会话数。 */
    fun deleteOlderThan(context: Context, cutoffTs: Long): Int {
        val ctx = context.applicationContext
        synchronized(lock) {
            closeWriterLocked()
            try {
                writeSessionsLocked(ctx)
            } catch (_: Throwable) {
            }
            val removed = try {
                deleteOlderThanInDir(ctx.filesDir, cutoffTs)
            } catch (_: Throwable) {
                0
            }
            sessions.clear()
            try {
                sessions.addAll(readSessionsIn(ctx.filesDir))
            } catch (_: Throwable) {
            }
            if (sessions.isEmpty()) {
                val now = System.currentTimeMillis()
                sessions.add(Session(now, now, 0))
                try {
                    writeSessionsLocked(ctx)
                } catch (_: Throwable) {
                }
            }
            loadRowsLocked(ctx)
            return removed
        }
    }

    // ------------------------------------------------------------------
    // 文件列表与全量导出
    // ------------------------------------------------------------------

    private fun recordsDir(filesDir: File): File = File(filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    /** 全部历史记录文件（旧 → 新）：旧版单文件在前，之后按日期排序。 */
    private fun recordFilesIn(filesDir: File): List<File> {
        val list = ArrayList<File>()
        val legacyOld = File(filesDir, "$LEGACY_FILE.1")
        val legacy = File(filesDir, LEGACY_FILE)
        if (legacyOld.exists() && legacyOld.length() > 0) list.add(legacyOld)
        if (legacy.exists() && legacy.length() > 0) list.add(legacy)
        val dir = File(filesDir, DIR_NAME)
        val dayFiles = dir.listFiles { f ->
            f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".csv")
        } ?: emptyArray()
        list.addAll(dayFiles.sortedBy { it.name })
        return list
    }

    /** 全部历史文件总字节数（界面显示用）。 */
    fun totalBytes(context: Context): Long {
        return try {
            recordFilesIn(context.applicationContext.filesDir).sumOf { it.length() }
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
        val files = recordFilesIn(ctx.filesDir)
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

    // ------------------------------------------------------------------
    // 会话文件
    // ------------------------------------------------------------------

    private fun readSessionsIn(filesDir: File): MutableList<Session> {
        val out = ArrayList<Session>()
        val f = File(recordsDir(filesDir), SESSIONS_FILE)
        if (!f.exists()) return out
        try {
            BufferedReader(InputStreamReader(FileInputStream(f), Charsets.UTF_8)).use { br ->
                while (true) {
                    val line = br.readLine() ?: break
                    val c = line.trim().split(',')
                    if (c.size < 3) continue
                    val start = c[0].toLongOrNull() ?: continue
                    val end = c[1].toLongOrNull() ?: start
                    val count = c[2].toIntOrNull() ?: 0
                    out.add(Session(start, end, count))
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun writeSessionsIn(filesDir: File, list: List<Session>) {
        try {
            val f = File(recordsDir(filesDir), SESSIONS_FILE)
            val tmp = File(f.parentFile, "$SESSIONS_FILE.tmp")
            BufferedWriter(OutputStreamWriter(FileOutputStream(tmp, false), Charsets.UTF_8)).use { bw ->
                for (s in list) {
                    bw.write("${s.startTs},${s.endTs},${s.count}")
                    bw.write("\n")
                }
            }
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------
    // 删除实现（纯文件操作，接受 filesDir 便于单测）
    // ------------------------------------------------------------------

    internal fun deleteAllInDir(filesDir: File): Boolean {
        for (f in recordFilesIn(filesDir)) {
            try {
                f.delete()
            } catch (_: Throwable) {
            }
        }
        try {
            File(recordsDir(filesDir), SESSIONS_FILE).delete()
        } catch (_: Throwable) {
        }
        return true
    }

    /**
     * 删除 [cutoffTs] 之前的记录：
     *  - 整天（次日 0 点 <= cutoff）的日期文件直接删除；
     *  - 边界日期文件与旧版 legacy 文件逐行过滤，保留 ts >= cutoff；
     *  - 会话：endTs < cutoff 的整条删除，跨边界的把 startTs 截到 cutoff。
     * 返回被整条删除的会话数。
     */
    internal fun deleteOlderThanInDir(filesDir: File, cutoffTs: Long): Int {
        for (f in recordFilesIn(filesDir)) {
            try {
                val dayEnd = dayFileEndTs(f)
                if (dayEnd != null && dayEnd <= cutoffTs) {
                    f.delete()
                    continue
                }
                filterFileByCutoff(f, cutoffTs)
            } catch (_: Throwable) {
            }
        }
        val list = readSessionsIn(filesDir)
        val kept = ArrayList<Session>()
        var removed = 0
        for (s in list) {
            if (s.endTs < cutoffTs) {
                removed++
            } else {
                kept.add(if (s.startTs < cutoffTs) s.copy(startTs = cutoffTs) else s)
            }
        }
        writeSessionsIn(filesDir, kept)
        return removed
    }

    /** 日期文件名 `npu_records_YYYYMMDD.csv` 对应那一天的结束时刻（次日 00:00）；非日期文件返回 null。 */
    private fun dayFileEndTs(f: File): Long? {
        val name = f.name
        if (!name.startsWith(FILE_PREFIX) || !name.endsWith(".csv")) return null
        val day = name.removePrefix(FILE_PREFIX).removeSuffix(".csv")
        if (day.length != 8 || day.any { !it.isDigit() }) return null
        return try {
            val d = dayFmt.parse(day) ?: return null
            d.time + 24L * 3600_000L
        } catch (_: Throwable) {
            null
        }
    }

    /** 逐行过滤文件，只保留 ts >= cutoff 的数据行；无保留行则删除文件。返回保留行数。 */
    private fun filterFileByCutoff(f: File, cutoffTs: Long): Int {
        val tmp = File(f.parentFile, f.name + ".tmp")
        var kept = 0
        try {
            BufferedReader(InputStreamReader(FileInputStream(f), Charsets.UTF_8)).use { br ->
                BufferedWriter(OutputStreamWriter(FileOutputStream(tmp, false), Charsets.UTF_8)).use { bw ->
                    var first = true
                    while (true) {
                        val line = br.readLine() ?: break
                        val t = line.trim()
                        if (t.isEmpty()) continue
                        if (first) {
                            first = false
                            if (t.startsWith("time,")) {
                                bw.write(t)
                                bw.write("\n")
                                continue
                            }
                        }
                        val ts = t.split(',').getOrNull(1)?.trim()?.toLongOrNull()
                        if (ts != null && ts >= cutoffTs) {
                            bw.write(t)
                            bw.write("\n")
                            kept++
                        }
                    }
                }
            }
            f.delete()
            if (kept == 0) {
                tmp.delete()
            } else {
                tmp.renameTo(f)
            }
        } catch (_: Throwable) {
            try {
                tmp.delete()
            } catch (_: Throwable) {
            }
        }
        return kept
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
