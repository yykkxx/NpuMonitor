package com.yykkxx.npumonitor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 应用更新检查与下载：
 *  - 更新元数据源：GitHub raw 的 update.json + jsDelivr / gh-proxy / ghfast 镜像，
 *    再回退到 GitHub Releases API；
 *  - APK 下载源：GitHub Release 原始地址 + gh-proxy / ghfast / ghproxy 镜像依次尝试；
 *  - 下载完成后校验包名、版本号与签名（必须与当前安装包一致），防止镜像篡改；
 *  - 安装通过系统 PackageInstaller 界面完成（需「安装未知应用」权限）。
 */
object UpdateChecker {

    data class UpdateInfo(
        val versionName: String,
        val notes: String,
        val apkUrls: List<String>
    )

    sealed class CheckResult {
        data class Available(val info: UpdateInfo) : CheckResult()
        data class Latest(val versionName: String) : CheckResult()
        data class Failed(val message: String) : CheckResult()
    }

    data class DownloadResult(
        val success: Boolean,
        val file: File? = null,
        val error: String? = null
    )

    private const val GITHUB_API_LATEST = "https://api.github.com/repos/yykkxx/NpuMonitor/releases/latest"
    private const val REPO_URL = "https://github.com/yykkxx/NpuMonitor"

    /** 更新元数据源：GitHub raw 与常用镜像。 */
    private val metaUrls = listOf(
        "https://raw.githubusercontent.com/yykkxx/NpuMonitor/master/update.json",
        "https://cdn.jsdelivr.net/gh/yykkxx/NpuMonitor@master/update.json",
        "https://gh-proxy.com/https://raw.githubusercontent.com/yykkxx/NpuMonitor/master/update.json",
        "https://ghfast.top/https://raw.githubusercontent.com/yykkxx/NpuMonitor/master/update.json"
    )

    /** 给 GitHub 地址追加常用镜像前缀（顺序：原站 -> gh-proxy -> ghfast -> ghproxy）。 */
    fun mirrorUrls(url: String): List<String> {
        val list = ArrayList<String>()
        list.add(url)
        if (url.startsWith("https://github.com/")) {
            list.add("https://gh-proxy.com/$url")
            list.add("https://ghfast.top/$url")
            list.add("https://ghproxy.net/$url")
        }
        return list.distinct()
    }

    fun currentVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (_: Throwable) {
        "0"
    }

    /** 版本号比较：按点分数字逐段比较，返回 >0 表示 a 比 b 新。 */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.trim().removePrefix("v").split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
        val pb = b.trim().removePrefix("v").split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrNull(i) ?: 0
            val y = pb.getOrNull(i) ?: 0
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun open(urlStr: String, connectMs: Int = 8000, readMs: Int = 8000): HttpURLConnection {
        var current = urlStr
        for (i in 0..5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.connectTimeout = connectMs
            conn.readTimeout = readMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "NpuMonitor-Updater")
            conn.setRequestProperty("Accept", "application/json, */*")
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrEmpty()) throw IllegalStateException("重定向缺少 Location")
                current = URL(URL(current), loc).toString()
                continue
            }
            return conn
        }
        throw IllegalStateException("重定向次数过多")
    }

    private fun readText(url: String): String {
        val conn = open(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun urlsFromJson(o: JSONObject, ver: String): List<String> {
        val urls = ArrayList<String>()
        val arr = o.optJSONArray("apkUrls")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) urls.addAll(mirrorUrls(s))
            }
        }
        val single = o.optString("apk").trim()
        if (single.isNotEmpty()) urls.addAll(mirrorUrls(single))
        if (urls.isEmpty()) {
            urls.addAll(
                mirrorUrls("$REPO_URL/releases/download/v$ver/app-release.apk")
            )
        }
        return urls.distinct()
    }

    suspend fun check(ctx: Context): CheckResult = withContext(Dispatchers.IO) {
        val cur = currentVersion(ctx)
        var lastErr: String? = null

        // 1) update.json（GitHub raw + 镜像）
        for (u in metaUrls) {
            try {
                val o = JSONObject(readText(u))
                val ver = o.optString("versionName").trim().removePrefix("v")
                if (ver.isNotEmpty()) {
                    return@withContext if (compareVersions(ver, cur) > 0) {
                        CheckResult.Available(
                            UpdateInfo(
                                versionName = ver,
                                notes = o.optString("notes", ""),
                                apkUrls = urlsFromJson(o, ver)
                            )
                        )
                    } else {
                        CheckResult.Latest(ver)
                    }
                }
            } catch (t: Throwable) {
                lastErr = "镜像源失败：${t.message ?: t.javaClass.simpleName}"
            }
        }

        // 2) GitHub Releases API 兜底
        try {
            val o = JSONObject(readText(GITHUB_API_LATEST))
            val ver = o.optString("tag_name").trim().removePrefix("v")
            if (ver.isNotEmpty() && compareVersions(ver, cur) > 0) {
                val urls = ArrayList<String>()
                val assets = o.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk", true)) {
                            val u = a.optString("browser_download_url")
                            if (u.isNotEmpty()) urls.addAll(mirrorUrls(u))
                        }
                    }
                }
                if (urls.isNotEmpty()) {
                    return@withContext CheckResult.Available(
                        UpdateInfo(ver, o.optString("body", ""), urls.distinct())
                    )
                }
            } else if (ver.isNotEmpty()) {
                return@withContext CheckResult.Latest(ver)
            }
        } catch (t: Throwable) {
            lastErr = "GitHub API 失败：${t.message ?: t.javaClass.simpleName}"
        }

        CheckResult.Failed(lastErr ?: "无法连接更新源（GitHub 与镜像均不可用）")
    }

    suspend fun download(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (Long, Long) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        var lastErr: String? = null
        for ((idx, url) in info.apkUrls.withIndex()) {
            val tmp = File(dir, "update-${idx}.apk")
            try {
                if (tmp.exists()) tmp.delete()
                val conn = open(url, connectMs = 10000, readMs = 20000)
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    throw IllegalStateException("HTTP $code")
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            onProgress(downloaded, total)
                        }
                    }
                }
                conn.disconnect()
                if (tmp.length() < 1024 * 1024) throw IllegalStateException("文件过小")
                val verify = verifyApk(ctx, tmp)
                if (verify != null) throw IllegalStateException(verify)
                return@withContext DownloadResult(true, tmp)
            } catch (t: Throwable) {
                lastErr = "下载源 ${idx + 1} 失败：${t.message ?: t.javaClass.simpleName}"
                try { tmp.delete() } catch (_: Throwable) {}
            }
        }
        DownloadResult(false, null, lastErr ?: "所有下载源均失败")
    }

    // ------------------------------------------------------------------
    // 签名与包名校验（防止镜像返回被篡改的 APK）
    // ------------------------------------------------------------------
    private fun sha256(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format("%02x", it) }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(ctx: Context, apk: File?): List<String> {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = if (apk == null) {
            pm.getPackageInfo(ctx.packageName, flags)
        } else {
            pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return emptyList()
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: return emptyList()
            val signers = si.apkContentsSigners ?: si.signingCertificateHistory ?: return emptyList()
            signers.map { sha256(it.toByteArray()) }
        } else {
            (info.signatures ?: return emptyList()).map { sha256(it.toByteArray()) }
        }
    }

    private fun verifyApk(ctx: Context, apk: File): String? {
        return try {
            val pm = ctx.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
                ?: return "无法解析下载的 APK"
            if (archive.packageName != ctx.packageName) {
                return "包名不匹配（${archive.packageName}），已拒绝安装"
            }
            val newVer = archive.versionName ?: "0"
            if (compareVersions(newVer, currentVersion(ctx)) <= 0) {
                return "下载的版本 v$newVer 未高于当前版本，已拒绝"
            }
            val own = signerDigests(ctx, null)
            val new = signerDigests(ctx, apk)
            if (own.isEmpty() || new.isEmpty() || new.none { own.contains(it) }) {
                return "签名校验失败（与当前安装包不一致），已拒绝安装"
            }
            null
        } catch (t: Throwable) {
            "APK 校验异常：${t.message ?: t.javaClass.simpleName}"
        }
    }

    /**
     * 调起系统安装器。
     * @return "started" / "need_permission" / 错误说明
     */
    fun install(ctx: Context, file: File): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            try {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
            }
            return "need_permission"
        }
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i)
            "started"
        } catch (t: Throwable) {
            "启动安装器失败：${t.message ?: t.javaClass.simpleName}"
        }
    }
}
