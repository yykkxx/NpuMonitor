package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordStoreTest {

    @Test
    fun csvHasBomHeaderAndRow() {
        val p = HistoryPoint(
            ts = 1700000000000L,
            npuPct = 42,
            hmxPct = 30,
            hvxPct = 42,
            q6Kcps = 5000,
            cpuPct = 23.5f,
            gpuPct = 8f,
            gpuMhz = 903,
            memPct = 55f,
            memUsedMb = 4000,
            socTempC = 42.5f,
            battTempC = 33f,
            cdspKhz = 614000,
            hmxClkHz = 1000000,
            hmxPower = "ON",
            lpmCount = 17,
            appCpuPct = 1.5f,
            appMemMb = 42f
        )
        val csv = RecordStore.buildCsv(listOf(RecordStore.Row(p.ts, "root", p)))
        assertTrue(csv.startsWith("\uFEFFtime,ts,backend,npu_pct,hmx_pct,hvx_pct,q6_kcps"))
        val lines = csv.trim().split("\r\n")
        assertEquals(2, lines.size)
        assertTrue(
            lines[1].endsWith(
                "root,42,30,42,5000,23.5,8.0,903,55.0,4000,42.5,33.0,614000,1000000,ON,17,1.50,42.00"
            )
        )
    }

    @Test
    fun emptyCsvStillHasHeader() {
        val csv = RecordStore.buildCsv(emptyList())
        val lines = csv.trim().split("\r\n")
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("npu_pct"))
    }
}
