package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    @Test
    fun exportsHeaderAndDynamicCoreColumns() {
        val history = listOf(
            HistoryPoint(
                ts = 1700000000000L,
                npuPct = 12,
                hmxPct = 5,
                hvxPct = 12,
                q6Kcps = 3200,
                cpuPct = 23.5f,
                gpuPct = 8f,
                gpuMhz = 903,
                memPct = 55f,
                memUsedMb = 4000,
                memTotalMb = 7812,
                socTempC = 42.5f,
                battTempC = 33f,
                cdspKhz = 614000,
                hmxClkHz = 1000000,
                hmxPower = "ON",
                lpmCount = 17,
                corePct = listOf(10f, 20f, 30f, 40f),
                coreFreqMhz = listOf(2000, 2500, 2800, 3000),
                appCpuPct = 1.5f,
                appMemMb = 42f
            )
        )
        val csv = CsvExporter.buildCsv(history)
        assertTrue(csv.startsWith("\uFEFFtime,npu_pct,hmx_pct,hvx_pct"))
        assertTrue(csv.contains(",core7_pct"))
        assertTrue(csv.contains(",core7_mhz"))
        val rows = csv.split("\r\n").filter { it.isNotBlank() }
        assertEquals(2, rows.size)
        val row = rows[1]
        assertTrue(row.contains("12,5,12,3200"))
        assertTrue(row.contains("10.00,20.00,30.00,40.00"))
        assertTrue(row.contains("2000,2500,2800,3000"))
        assertTrue(row.contains("1.50,42.00"))
    }
}
