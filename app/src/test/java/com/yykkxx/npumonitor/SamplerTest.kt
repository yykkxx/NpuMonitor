package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 针对 Sampler.parse 的纯 JVM 单元测试（不依赖 Android 框架）。
 * 用合成的 master_cdsp_stats 输出验证字段解析与换算逻辑。
 */
class SamplerTest {

    private fun raw(
        hmx: Int = 12,
        hvx: Int = 37,
        cpuLine: String = "cpu  100 0 100 800 0 0 0 0 0 0"
    ): String = """
        @@NPU@@
        sysMon stats:

        Core clock(KHz): 614000
        HMX Power state: ON
        HMX Clock(KHz): 1000

        LPM stats:

        Count = 17
        Last Entered At = 100
        Last Exited At = 200
        Accumulated Duration = 2000

        Power Stats:

        0 : Core Clock(KHz) : 614 	Active Time(sec) : 10
        Current core clock(KHz) = 614000

        Q6 load:

        Average Q6 load in KCPS = 5321

        HMX stats:

        HMX utilization in percentage = $hmx

        HVX Stats:

        HVX utilization in percentage = $hvx
        @@CPU@@
        $cpuLine
        @@MEM@@
        MemTotal:        8000000 kB
        MemFree:         2000000 kB
        MemAvailable:    4000000 kB
        Buffers:          100000 kB
        Cached:          1000000 kB
        @@GPU@@
        25
        @@BATT@@
        320
        @@THERM@@
        cpu-0-0=45000
        battery=33000
        @@END@@
    """.trimIndent()

    @Test
    fun parseNpuFields() {
        Sampler.parse(raw()) // 预热 CPU 差分
        val s = Sampler.parse(raw())
        val n = s.npu
        assertTrue(n.valid)
        assertEquals(12, n.hmxPct)
        assertEquals(37, n.hvxPct)
        assertEquals(37, n.utilPct)
        assertEquals(5321, n.q6Kcps)
        assertEquals(614000, n.clkKhz)
        assertEquals(1000, n.hmxClkKhz)
        assertEquals("ON", n.hmxPower)
        assertEquals(17, n.lpmCount)
        assertNull(n.error)
    }

    @Test
    fun parseSystemFields() {
        Sampler.parse(raw()) // 第一次采样仅建立 CPU 基准
        // 第二轮：总时间 1000 -> 2000，空闲 800 -> 1600，CPU 应为 20%
        val s = Sampler.parse(raw(cpuLine = "cpu  200 0 200 1600 0 0 0 0 0 0"))
        assertNotNull(s.sys.cpuPct)
        assertEquals(20f, s.sys.cpuPct!!, 0.01f)
        assertEquals(25f, s.sys.gpuPct!!, 0.01f)
        assertEquals(50f, s.sys.memPct!!, 0.01f)
        assertEquals(7812, s.sys.memTotalMb)
        assertEquals(32f, s.sys.batteryTempC!!, 0.01f)
        assertEquals(45f, s.sys.socTempC!!, 0.01f)
    }

    @Test
    fun parseMissingNodeGivesError() {
        val s = Sampler.parse("@@NPU@@\n@@CPU@@\n@@END@@\n")
        assertFalse(s.npu.valid)
        assertNull(s.npu.utilPct)
        assertNotNull(s.npu.error)
    }

    @Test
    fun parseFeatureUnavailableGivesError() {
        val body = "@@NPU@@\nHMX stats not available, error code: -2\nHVX stats not available, error code: -2\n@@END@@\n"
        val s = Sampler.parse(body)
        assertFalse(s.npu.valid)
        assertTrue(s.npu.error!!.contains("HMX/HVX"))
    }

    @Test
    fun parsePerCoreCpuAndGpuFreq() {
        val base = """
            @@NPU@@
            HMX utilization in percentage = 1
            HVX utilization in percentage = 2
            @@CPU@@
            cpu  100 0 100 800 0 0 0 0 0 0
            cpu0 50 0 50 400 0 0 0 0 0 0
            cpu1 50 0 50 400 0 0 0 0 0 0
            @@FREQ@@
            /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq=2000000
            /sys/devices/system/cpu/cpu1/cpufreq/scaling_cur_freq=2500000
            @@GPU@@
            8
            @@GPUFREQ@@
            903000000
            @@END@@
        """.trimIndent()
        val second = """
            @@NPU@@
            HMX utilization in percentage = 3
            HVX utilization in percentage = 4
            @@CPU@@
            cpu  200 0 200 1600 0 0 0 0 0 0
            cpu0 100 0 100 2000 0 0 0 0 0 0
            cpu1 100 0 100 600 0 0 0 0 0 0
            @@FREQ@@
            /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq=2000000
            /sys/devices/system/cpu/cpu1/cpufreq/scaling_cur_freq=2500000
            @@GPU@@
            8
            @@GPUFREQ@@
            903000000
            @@END@@
        """.trimIndent()
        Sampler.resetCpu()
        Sampler.parse(base)
        val s = Sampler.parse(second)
        assertEquals(2, s.sys.cores.size)
        assertEquals(0, s.sys.cores[0].index)
        // cpu0: dTotal=1700, dIdle=1600 -> 100/1700 = 5.88%
        assertEquals(5.88f, s.sys.cores[0].pct ?: -1f, 0.05f)
        // cpu1: dTotal=300, dIdle=200 -> 100/300 = 33.33%
        assertEquals(33.33f, s.sys.cores[1].pct ?: -1f, 0.05f)
        assertEquals(2000, s.sys.cores[0].freqMhz)
        assertEquals(2500, s.sys.cores[1].freqMhz)
        assertEquals(903, s.sys.gpuMhz)
    }
}
