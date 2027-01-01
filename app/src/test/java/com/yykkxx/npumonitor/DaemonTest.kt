package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 守护采样进程：块拆分与循环脚本生成的纯 JVM 测试。 */
class DaemonTest {

    @Test
    fun markerBlockReaderSplitsBlocks() {
        val reader = MarkerBlockReader()
        assertNull(reader.feed("@@BEGIN@@"))
        assertNull(reader.feed("@@NPU@@"))
        assertNull(reader.feed("HMX utilization in percentage = 12"))
        assertNull(reader.feed("@@END@@"))
        val block = reader.feed("@@SAMPLE_END@@")
        assertTrue(block!!.contains("HMX utilization in percentage = 12"))
        // 第二块
        assertNull(reader.feed("@@BEGIN@@"))
        assertNull(reader.feed("data2"))
        val block2 = reader.feed("@@SAMPLE_END@@")
        assertEquals("data2\n", block2)
        // 未配对的行被忽略
        assertNull(reader.feed("orphan"))
    }

    @Test
    fun loopScriptContainsMarkersAndInterval() {
        val script = Sampler.buildLoopScript("0.2")
        assertTrue(script.contains("@@BEGIN@@"))
        assertTrue(script.contains("@@SAMPLE_END@@"))
        assertTrue(script.contains("sleep '0.2'"))
        assertTrue(script.contains("while true"))
        assertTrue(script.contains("master_cdsp_stats"))
        // 高频采样不得 fork 外部进程读取（只能有 sleep 一个外部命令）
        assertTrue(!script.contains("cat "))
        assertTrue(!script.contains("head "))
    }
}
