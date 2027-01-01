package com.yykkxx.npumonitor

import android.app.Application
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import rikka.shizuku.Shizuku

class NpuApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // 载入上次的详细记录（后台服务持续追加 npu_records.csv）
        try {
            RecordStore.init(this)
        } catch (_: Throwable) {
        }
        // 提前注册 Shizuku 权限结果监听，避免授权回调丢失；
        // 显式指定主线程 Handler，确保回调里可以安全刷新 Compose 状态与弹 Toast。
        try {
            Shizuku.addRequestPermissionResultListener(
                { _, grantResult ->
                    ShizukuPermissionEvents.onResult(grantResult == PackageManager.PERMISSION_GRANTED)
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: Throwable) {
        }
    }
}

/** 简单的进程内事件总线：Shizuku 授权结果通知界面刷新。 */
object ShizukuPermissionEvents {
    @Volatile
    var lastResult: Boolean? = null
        private set

    @Volatile
    var listener: ((Boolean) -> Unit)? = null

    fun onResult(granted: Boolean) {
        lastResult = granted
        listener?.invoke(granted)
    }
}
