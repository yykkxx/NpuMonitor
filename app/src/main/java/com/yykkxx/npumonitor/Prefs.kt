package com.yykkxx.npumonitor

import android.content.Context
import org.json.JSONObject

/**
 * 轻量偏好存储 + JSON 备份/恢复。
 */
class Prefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("npu_prefs", Context.MODE_PRIVATE)

    /** 是否使用深色主题；默认 false（亮色主题） */
    var darkMode: Boolean
        get() = sp.getBoolean(KEY_DARK, false)
        set(value) = sp.edit().putBoolean(KEY_DARK, value).apply()

    /**
     * 采样间隔（毫秒）。0 表示动态采样率：
     * 负载高/变化快时最高提到 100ms（约 10Hz），空闲时回落到 500ms。
     */
    var intervalMs: Long
        get() = sp.getLong(KEY_INTERVAL, 0L).let { if (it == 0L) 0L else it.coerceIn(100L, 10000L) }
        set(value) = sp.edit().putLong(
            KEY_INTERVAL,
            if (value <= 0L) 0L else value.coerceIn(100L, 10000L)
        ).apply()

    /** auto / root / shizuku */
    var backend: String
        get() = sp.getString(KEY_BACKEND, "auto") ?: "auto"
        set(value) = sp.edit().putString(KEY_BACKEND, value).apply()

    var showOverlay: Boolean
        get() = sp.getBoolean(KEY_OVERLAY, false)
        set(value) = sp.edit().putBoolean(KEY_OVERLAY, value).apply()

    var overlayX: Int
        get() = sp.getInt(KEY_OX, 24)
        set(value) = sp.edit().putInt(KEY_OX, value).apply()

    var overlayY: Int
        get() = sp.getInt(KEY_OY, 160)
        set(value) = sp.edit().putInt(KEY_OY, value).apply()

    var overlayExpanded: Boolean
        get() = sp.getBoolean(KEY_EXPANDED, true)
        set(value) = sp.edit().putBoolean(KEY_EXPANDED, value).apply()

    fun exportJson(): String = JSONObject().apply {
        put("version", 1)
        put("interval_ms", intervalMs)
        put("backend", backend)
        put("show_overlay", showOverlay)
        put("overlay_x", overlayX)
        put("overlay_y", overlayY)
        put("overlay_expanded", overlayExpanded)
        put("dark_mode", darkMode)
    }.toString(2)

    fun importJson(json: String): Boolean {
        return try {
            val o = JSONObject(json)
            if (o.has("interval_ms")) intervalMs = o.optLong("interval_ms", intervalMs)
            if (o.has("backend")) {
                val b = o.optString("backend", backend)
                if (b == "auto" || b == "root" || b == "shizuku") backend = b
            }
            if (o.has("show_overlay")) showOverlay = o.optBoolean("show_overlay", showOverlay)
            if (o.has("overlay_x")) overlayX = o.optInt("overlay_x", overlayX)
            if (o.has("overlay_y")) overlayY = o.optInt("overlay_y", overlayY)
            if (o.has("overlay_expanded")) overlayExpanded = o.optBoolean("overlay_expanded", overlayExpanded)
            if (o.has("dark_mode")) darkMode = o.optBoolean("dark_mode", darkMode)
            true
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val KEY_INTERVAL = "interval_ms"
        private const val KEY_BACKEND = "backend"
        private const val KEY_OVERLAY = "show_overlay"
        private const val KEY_OX = "overlay_x"
        private const val KEY_OY = "overlay_y"
        private const val KEY_EXPANDED = "overlay_expanded"
        private const val KEY_DARK = "dark_mode"
    }
}
