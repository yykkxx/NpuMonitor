package com.yykkxx.npumonitor

import android.os.Debug
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * 监视器自身开销：本进程 CPU 占用（/proc/self/stat 差分）与 PSS 内存。
 * 不依赖 root，用于回答“监控应用自己占多少资源”。
 */
object OwnUsage {

    private var lastTicks = -1L
    private var lastAt = 0L

    private val ticksPerSec: Long by lazy {
        try {
            Os.sysconf(OsConstants._SC_CLK_TCK).toLong().takeIf { it > 0 } ?: 100L
        } catch (_: Throwable) {
            100L
        }
    }

    fun reset() {
        lastTicks = -1L
        lastAt = 0L
    }

    fun sample(): Pair<Float?, Float?> {
        return Pair(readCpuPct(), readMemMb())
    }

    private fun readCpuPct(): Float? {
        return try {
            val text = File("/proc/self/stat").readText()
            val end = text.lastIndexOf(')')
            if (end < 0) return null
            val parts = text.substring(end + 1).trim().split(Regex("\\s+"))
            if (parts.size < 13) return null
            val utime = parts[11].toLongOrNull() ?: return null
            val stime = parts[12].toLongOrNull() ?: return null
            val ticks = utime + stime
            val now = SystemClock.elapsedRealtime()
            var pct: Float? = null
            if (lastAt > 0L && now > lastAt && ticks >= lastTicks) {
                val dtSec = (now - lastAt) / 1000f
                val cpuSec = (ticks - lastTicks) / ticksPerSec.toFloat()
                pct = (cpuSec / dtSec * 100f).coerceIn(0f, 100f)
            }
            lastTicks = ticks
            lastAt = now
            pct
        } catch (_: Throwable) {
            null
        }
    }

    private fun readMemMb(): Float? {
        return try {
            val mi = Debug.MemoryInfo()
            Debug.getMemoryInfo(mi)
            val pssMb = mi.totalPss / 1024f
            if (pssMb > 0f) {
                pssMb
            } else {
                Runtime.getRuntime().totalMemory() / 1048576f
            }
        } catch (_: Throwable) {
            try {
                Runtime.getRuntime().totalMemory() / 1048576f
            } catch (_: Throwable) {
                null
            }
        }
    }
}
