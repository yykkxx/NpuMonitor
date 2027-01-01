package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class RecordStoreDeleteTest {

    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val dayMs = 24L * 3600 * 1000

    private fun tmpDir(): File = Files.createTempDirectory("npurec").toFile()

    private fun dayFile(dir: File, dayStart: Long): File {
        val rec = File(dir, "records").apply { mkdirs() }
        return File(rec, "npu_records_${dayFmt.format(Date(dayStart))}.csv")
    }

    private fun writeCsv(f: File, vararg ts: Long) {
        f.writeText(
            buildString {
                append("time,ts,backend,npu_pct,hmx_pct,hvx_pct,q6_kcps,cpu_pct,gpu_pct,gpu_mhz,mem_pct,mem_used_mb,")
                append("soc_temp_c,batt_temp_c,cdsp_khz,hmx_clk_khz,hmx_power,lpm_count,app_cpu_pct,app_mem_mb\n")
                for (t in ts) append("t,$t,root,1,2,3,4,5,6,7,8,9,10,11,12,13,ON,14,1.00,2.00\n")
            }
        )
    }

    private fun todayMidnight(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    @Test
    fun deletesOldDaysFiltersBoundaryAndSessions() {
        val dir = tmpDir()
        val today = todayMidnight()
        val cutoff = System.currentTimeMillis() - 10 * dayMs

        val oldFile = dayFile(dir, today - 15 * dayMs)
        writeCsv(oldFile, today - 15 * dayMs + 3600_000, today - 15 * dayMs + 7200_000)

        // 边界日：10 天前当天，00:00:00 的记录应删、23:59:59 的记录应留
        val boundaryDay = today - 10 * dayMs
        val boundaryFile = dayFile(dir, boundaryDay)
        writeCsv(boundaryFile, boundaryDay, boundaryDay + 86_399_000)

        val recentFile = dayFile(dir, today - 2 * dayMs)
        writeCsv(recentFile, today - 2 * dayMs + 3600_000)

        val sessions = File(dir, "records/sessions.txt")
        sessions.writeText("${cutoff - 5000},${cutoff - 1000},10\n${cutoff + 1000},${cutoff + 5000},20\n")

        val removed = RecordStore.deleteOlderThanInDir(dir, cutoff)

        assertFalse(oldFile.exists())
        assertTrue(boundaryFile.exists())
        val boundaryLines = boundaryFile.readLines().filter { it.isNotBlank() }
        assertEquals(2, boundaryLines.size)
        assertTrue(boundaryLines[1].contains("${boundaryDay + 86_399_000}"))
        assertTrue(recentFile.exists())
        assertEquals(1, removed)
        val sLines = sessions.readLines().filter { it.isNotBlank() }
        assertEquals(1, sLines.size)
        assertTrue(sLines[0].startsWith("${cutoff + 1000}"))
    }

    @Test
    fun deleteAllRemovesAllRecordFilesAndSessions() {
        val dir = tmpDir()
        val today = todayMidnight()
        val f1 = dayFile(dir, today)
        writeCsv(f1, today + 1000, today + 2000)
        val legacy = File(dir, "npu_records.csv")
        legacy.writeText("header\n")
        File(dir, "records/sessions.txt").writeText("1,2,3\n")

        assertTrue(RecordStore.deleteAllInDir(dir))
        assertFalse(f1.exists())
        assertFalse(legacy.exists())
        assertFalse(File(dir, "records/sessions.txt").exists())
    }
}
