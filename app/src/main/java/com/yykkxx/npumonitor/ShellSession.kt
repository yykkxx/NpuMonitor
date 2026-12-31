package com.yykkxx.npumonitor

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 标记块读取器：把守护进程输出的
 *   @@BEGIN@@ ... @@SAMPLE_END@@
 * 拆成一个个完整采样块交给解析器。
 */
class MarkerBlockReader(
    private val begin: String = "@@BEGIN@@",
    private val end: String = "@@SAMPLE_END@@"
) {
    private val sb = StringBuilder()
    private var collecting = false

    @Synchronized
    fun feed(rawLine: String): String? {
        val line = rawLine.trimEnd('\r', '\n')
        if (line == begin) {
            collecting = true
            sb.setLength(0)
            return null
        }
        if (line == end) {
            if (collecting) {
                collecting = false
                val out = sb.toString()
                sb.setLength(0)
                return out
            }
            return null
        }
        if (collecting) {
            sb.appendLine(line)
        }
        return null
    }
}

/**
 * 常驻守护采样进程（daemon）：
 * 只启动一次 su / Shizuku/Sui 远程 shell，在设备端循环执行采样脚本并输出数据块；
 * App 持续读取 stdout，避免每次采样都拉起新进程。
 *
 * 进程退出 / 长时间无输出时通过回调通知上层做故障转移（切换通道或回退逐次采样）。
 */
class ShellSession(
    private val onBlock: (String) -> Unit,
    private val onEvent: (Event, String?) -> Unit
) {
    enum class Event { STARTED, EXITED, ERROR }

    private var process: Process? = null
    private var readerThread: Thread? = null
    private val blockReader = MarkerBlockReader()

    val startedAt: Long = System.currentTimeMillis()

    @Volatile
    var lastOutputAt: Long = 0L
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    /** 启动守护进程；backend 取 "root" 或 "shizuku"。 */
    fun start(backend: String, script: String): Boolean {
        if (isRunning) return true
        val p: Process = try {
            when (backend) {
                "root" -> {
                    val proc = ProcessBuilder("su", "-c", script)
                        .redirectErrorStream(true)
                        .start()
                    try { proc.outputStream.close() } catch (_: Throwable) {}
                    proc
                }
                "shizuku" -> {
                    val proc = Privilege.launchShizukuProcess(script)
                    if (proc == null) {
                        onEvent(Event.ERROR, "Shizuku/Sui 无法创建远程守护进程")
                        return false
                    }
                    try { proc.outputStream.close() } catch (_: Throwable) {}
                    proc
                }
                else -> {
                    onEvent(Event.ERROR, "未知通道：$backend")
                    return false
                }
            }
        } catch (t: Throwable) {
            onEvent(Event.ERROR, "启动守护进程失败：${t.message ?: t.javaClass.simpleName}")
            return false
        }
        process = p
        isRunning = true
        lastOutputAt = 0L
        onEvent(Event.STARTED, null)
        readerThread = Thread {
            readLoop(p)
        }.apply {
            name = "npu-daemon-reader"
            isDaemon = true
            start()
        }
        return true
    }

    private fun readLoop(p: Process) {
        try {
            val br: BufferedReader = BufferedReader(InputStreamReader(p.inputStream))
            br.use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    lastOutputAt = System.currentTimeMillis()
                    blockReader.feed(line)?.let { block -> onBlock(block) }
                }
            }
        } catch (_: Throwable) {
        }
        isRunning = false
        val code = try {
            p.exitValue()
        } catch (_: Throwable) {
            -1
        }
        onEvent(Event.EXITED, "守护进程退出（code=$code）")
    }

    fun stop() {
        isRunning = false
        try { process?.destroy() } catch (_: Throwable) {}
        try { process?.destroyForcibly() } catch (_: Throwable) {}
        process = null
        readerThread = null
    }
}
