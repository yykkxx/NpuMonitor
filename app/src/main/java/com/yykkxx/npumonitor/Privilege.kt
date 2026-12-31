package com.yykkxx.npumonitor

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 提权通道管理：
 *   1) Root（su）：直接以 uid=0 执行读取脚本；
 *   2) Shizuku / Sui：使用 Shizuku API。Sui 是 Magisk 模块形态的 Shizuku 实现，
 *      对外暴露同一套 Shizuku API（Binder 由 system_server 转发），因此统一按
 *      Shizuku API 调用，并在界面/诊断中显示当前连接的是 Shizuku 还是 Sui。
 *
 * 所有读取都通过同一条 shell 脚本批量完成，避免每秒多次拉起 su。
 */
object Privilege {

    data class ExecResult(
        val ok: Boolean,
        val stdout: String,
        val error: String? = null,
        val backend: String = "none"
    )

    data class RootInfo(
        val granted: Boolean = false,
        val suPath: String? = null,
        val uidLine: String? = null,
        val manager: String = "未知",
        val selinux: String? = null,
        val suiModule: Boolean = false,
        val raw: String = "",
        val checkedAt: Long = 0L
    )

    data class ShizukuState(
        val binderAlive: Boolean = false,
        val granted: Boolean = false,
        val uid: Int? = null,
        val provider: String = "",
        val text: String = ""
    )

    private val rootCache = AtomicReference<RootInfo?>(null)
    @Volatile
    private var rootCacheAt = 0L

    @Volatile
    var lastRootError: String? = null
        private set

    // ------------------------------------------------------------------
    // 进程执行辅助
    // ------------------------------------------------------------------
    private fun execProcess(p: Process, timeoutMs: Long): ExecResult {
        val sb = StringBuilder()
        val reader = Thread {
            try {
                p.inputStream.bufferedReader().use { r ->
                    r.forEachLine { line -> sb.appendLine(line) }
                }
            } catch (_: Throwable) {
            }
        }
        reader.isDaemon = true
        reader.start()

        val finished = try {
            p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!finished) {
            try { p.destroyForcibly() } catch (_: Throwable) {}
            try { reader.join(300) } catch (_: Throwable) {}
            return ExecResult(false, sb.toString(), "执行超时（${timeoutMs}ms）")
        }
        try { reader.join(800) } catch (_: Throwable) {}
        val code = try { p.exitValue() } catch (_: Throwable) { -1 }
        val out = sb.toString()
        return if (code == 0) {
            ExecResult(true, out)
        } else {
            ExecResult(false, out, "进程退出码 $code")
        }
    }

    fun runRoot(cmd: String, timeoutMs: Long = 5000L): ExecResult {
        return try {
            val p = ProcessBuilder("su", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            try { p.outputStream.close() } catch (_: Throwable) {}
            execProcess(p, timeoutMs).copy(backend = "root")
        } catch (t: Throwable) {
            ExecResult(false, "", "无法启动 su：${t.message ?: t.javaClass.simpleName}", "root")
        }
    }

    // ------------------------------------------------------------------
    // Shizuku / Sui（同一套 Shizuku API）
    // ------------------------------------------------------------------
    fun isShizukuBinderAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasShizukuPermission(): Boolean = try {
        if (!Shizuku.pingBinder()) false
        else if (Shizuku.isPreV11()) true
        else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /** 是否检测到 Sui（Magisk 模块或 rikka.sui 包）。 */
    fun isSuiPresent(context: Context?): Boolean {
        val cached = rootCache.get()
        if (cached?.suiModule == true) return true
        if (context != null) {
            try {
                val pm = context.applicationContext.packageManager
                pm.getPackageInfo("rikka.sui", 0)
                return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    fun shizukuState(context: Context? = null): ShizukuState {
        return try {
            if (!Shizuku.pingBinder()) {
                return ShizukuState(
                    binderAlive = false,
                    granted = false,
                    uid = null,
                    provider = "",
                    text = "Shizuku/Sui：未连接（服务未运行或未安装）"
                )
            }
            val granted = hasShizukuPermission()
            val uid = try { Shizuku.getUid() } catch (_: Throwable) { null }
            val provider = if (isSuiPresent(context)) "Sui" else "Shizuku"
            val identity = when (uid) {
                0 -> "root 身份"
                2000 -> "shell 身份"
                null -> "身份未知"
                else -> "uid $uid"
            }
            val permText = if (granted) "已授权" else "未授权"
            ShizukuState(
                binderAlive = true,
                granted = granted,
                uid = uid,
                provider = provider,
                text = "Shizuku/Sui：$provider 已连接 · $identity · $permText"
            )
        } catch (t: Throwable) {
            ShizukuState(
                binderAlive = false,
                granted = false,
                uid = null,
                provider = "",
                text = "Shizuku/Sui：状态异常（${t.message ?: t.javaClass.simpleName}）"
            )
        }
    }

    fun shizukuSummary(context: Context? = null): String = shizukuState(context).text

    fun runShizuku(cmd: String, timeoutMs: Long = 5000L): ExecResult {
        if (!isShizukuBinderAlive()) {
            return ExecResult(false, "", "Shizuku/Sui 服务未运行", "shizuku")
        }
        if (!hasShizukuPermission()) {
            return ExecResult(false, "", "Shizuku/Sui 尚未授权", "shizuku")
        }
        return try {
            val p = newShizukuProcess(cmd)
                ?: return ExecResult(false, "", "当前 Shizuku/Sui 版本不支持创建远程进程", "shizuku")
            try { p.outputStream.close() } catch (_: Throwable) {}
            execProcess(p, timeoutMs).copy(backend = "shizuku")
        } catch (t: Throwable) {
            ExecResult(false, "", "Shizuku/Sui 执行失败：${t.message ?: t.javaClass.simpleName}", "shizuku")
        }
    }

    /**
     * Shizuku 13.1.5 把 newProcess 设为 private（仅内部使用），这里通过反射调用
     * 同一个库内的私有静态方法取回 ShizukuRemoteProcess。Shizuku/Sui 是普通应用依赖，
     * 不受 Android 隐藏 API 限制。
     */
    private val newProcessMethod by lazy {
        try {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }
        } catch (_: Throwable) {
            null
        }
    }

    /** 供守护采样进程使用：通过 Shizuku/Sui 创建常驻远程 shell 进程。 */
    fun launchShizukuProcess(cmd: String): Process? = newShizukuProcess(cmd)

    private fun newShizukuProcess(cmd: String): Process? {
        return try {
            newProcessMethod?.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
        } catch (_: Throwable) {
            null
        }
    }

    // ------------------------------------------------------------------
    // Root 探测
    // ------------------------------------------------------------------
    @Synchronized
    private fun refreshRootBlocking(): RootInfo {
        val cmd = buildString {
            appendLine("id 2>&1")
            appendLine("echo __SU__")
            appendLine("command -v su 2>/dev/null")
            appendLine("echo __SEL__")
            appendLine("getenforce 2>/dev/null")
            appendLine("echo __MGR__")
            appendLine("ls -d /data/adb/magisk /data/adb/ksu /data/adb/ap /data/adb/modules 2>/dev/null")
            appendLine("echo __SUI__")
            appendLine("ls -d /data/adb/modules/sui /data/adb/sui 2>/dev/null")
            appendLine("echo __END__")
        }
        val r = runRoot(cmd, 7000)
        lastRootError = if (r.ok) null else r.error
        val text = r.stdout

        fun block(name: String): String {
            val m = Regex("__${name}__\\s*\\n([\\s\\S]*?)(?=\\n__[A-Z]+__|$)").find(text)
            return m?.groupValues?.getOrNull(1)?.trim() ?: ""
        }

        val idLine = text.lineSequence().firstOrNull { it.contains("uid=") }?.trim()
        val granted = r.ok && idLine?.contains("uid=0") == true
        val suPath = block("SU").lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val selinux = block("SEL").lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val mgr = block("MGR")
        val suiBlock = block("SUI")
        val sui = suiBlock.isNotEmpty() ||
            mgr.contains("/data/adb/modules/sui") ||
            mgr.contains("/data/adb/sui")
        val manager = when {
            mgr.contains("/data/adb/magisk") -> "Magisk"
            mgr.contains("/data/adb/ksu") -> "KernelSU"
            mgr.contains("/data/adb/ap") -> "APatch"
            else -> if (granted) "未知（非主流管理器）" else "未授权"
        }

        val info = RootInfo(
            granted = granted,
            suPath = suPath,
            uidLine = idLine,
            manager = manager,
            selinux = selinux,
            suiModule = sui,
            raw = text.trim(),
            checkedAt = System.currentTimeMillis()
        )
        rootCache.set(info)
        rootCacheAt = System.currentTimeMillis()
        return info
    }

    /** 强制重新检测 Root（用户点击“检测 Root”时调用，可能弹出授权框）。 */
    suspend fun refreshRoot(): RootInfo = withContext(Dispatchers.IO) {
        refreshRootBlocking()
    }

    /** 自动检测：若已有缓存直接复用，避免启动时重复弹 su 授权框。 */
    fun ensureRootBlocking(): RootInfo = synchronized(this) {
        rootCache.get() ?: refreshRootBlocking()
    }

    suspend fun ensureRoot(): RootInfo = withContext(Dispatchers.IO) {
        ensureRootBlocking()
    }

    fun cachedRoot(): RootInfo? = rootCache.get()

    // ------------------------------------------------------------------
    // 统一执行入口（含自动回退）
    // ------------------------------------------------------------------
    suspend fun run(cmd: String, pref: String): ExecResult = withContext(Dispatchers.IO) {
        when (pref) {
            "root" -> runRoot(cmd)
            "shizuku" -> runShizuku(cmd)
            else -> runAuto(cmd)
        }
    }

    private fun runAuto(cmd: String): ExecResult {
        val cached = rootCache.get()

        // 1) 已确认 Root 可用：优先 Root
        if (cached?.granted == true) {
            val r = runRoot(cmd)
            if (r.ok) return r
            if (hasShizukuPermission()) {
                val s = runShizuku(cmd)
                if (s.ok) return s
            }
            return r
        }

        // 2) 已授权 Shizuku / Sui：先走 Shizuku API（Sui 以 root 运行时同样是 uid 0）
        if (hasShizukuPermission()) {
            val s = runShizuku(cmd)
            if (s.ok) return s
            val info = ensureRootBlocking()
            if (info.granted) {
                val r = runRoot(cmd)
                if (r.ok) return r
            }
            return s
        }

        // 3) 尚未探测过 Root：自动探测一次（可能弹出 su 授权框）
        val info = cached ?: ensureRootBlocking()
        if (info.granted) {
            val r = runRoot(cmd)
            if (r.ok) return r
        }

        // 4) 若期间刚完成 Shizuku / Sui 授权，再试一次
        if (hasShizukuPermission()) {
            val s = runShizuku(cmd)
            if (s.ok) return s
        }

        return ExecResult(
            false,
            "",
            "Root 未授权且 Shizuku/Sui 不可用。请在应用内点击「检测 Root」，或启动 Shizuku/Sui 并完成授权。",
            "none"
        )
    }

    // ------------------------------------------------------------------
    // 诊断报告（用于排障与备份）
    // ------------------------------------------------------------------
    suspend fun buildDiagnostics(context: Context): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        sb.appendLine("===== NPU 监视器诊断报告 =====")
        sb.appendLine("时间: $time")
        sb.appendLine("应用: ${context.packageName} v1.4.2")
        sb.appendLine("机型: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("root 检测: ${rootCache.get()?.let { "已授权=${it.granted}, 管理器=${it.manager}, su=${it.suPath}, SELinux=${it.selinux}, Sui模块=${it.suiModule}" } ?: "尚未检测"}")
        val shizuku = shizukuState(context)
        sb.appendLine("Shizuku/Sui: ${shizuku.text}（provider=${shizuku.provider}, uid=${shizuku.uid}, 授权=${shizuku.granted}）")
        sb.appendLine("debugfs 挂载点: ${Sampler.findDebugfs()}")
        val node = "${Sampler.findDebugfs()}/sysmon_subsystem_stats/master_cdsp_stats"
        sb.appendLine("目标节点: $node")
        val prefs = Prefs(context)
        sb.appendLine("偏好: interval=${prefs.intervalMs}ms, backend=${prefs.backend}, overlay=${prefs.showOverlay}, dark=${prefs.darkMode}")

        val root = refreshRootBlocking()
        sb.appendLine("Root 复检: granted=${root.granted}, uid=${root.uidLine}, su=${root.suPath}, manager=${root.manager}, selinux=${root.selinux}, suiModule=${root.suiModule}")
        if (!root.granted) {
            sb.appendLine("Root 原始输出: ${root.raw.take(400)}")
            lastRootError?.let { sb.appendLine("Root 错误: $it") }
        }

        val res = run(buildScriptForDiag(), prefs.backend)
        sb.appendLine("采样通道: backend=${res.backend}, ok=${res.ok}, error=${res.error ?: "无"}")
        sb.appendLine("----- 原始采样输出 -----")
        sb.appendLine(res.stdout.take(4000))
        sb.appendLine("----- 输出结束 -----")
        sb.toString()
    }

    private fun buildScriptForDiag(): String = Sampler.buildScript()
}
