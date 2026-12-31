package com.yykkxx.npumonitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * 轻量折线图 View，供窗口悬浮窗使用（不依赖 Compose / MPAndroidChart）。
 */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Series(
        val color: Int,
        val values: List<Float?>,
        val strokeDp: Float = 1.6f,
        val fill: Boolean = false
    )

    private var series: List<Series> = emptyList()
    private var yMax = 100f
    private var yMin = 0f
    private var gridColor = 0x22000000

    private val density = resources.displayMetrics.density
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    fun setData(
        lines: List<Series>,
        yMax: Float,
        yMin: Float = 0f,
        gridColor: Int
    ) {
        this.series = lines
        this.yMax = yMax
        this.yMin = yMin
        this.gridColor = gridColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 横向网格线
        gridPaint.color = gridColor
        for (i in 0..2) {
            val y = h * i / 2f
            canvas.drawLine(0f, y, w, y, gridPaint)
        }
        // 纵向网格线
        for (i in 1..3) {
            val x = w * i / 4f
            canvas.drawLine(x, 0f, x, h, gridPaint)
        }

        val range = (yMax - yMin).coerceAtLeast(1f)
        var totalPoints = 1
        for (s in series) totalPoints = maxOf(totalPoints, s.values.size)

        for (s in series) {
            val n = s.values.size
            if (n == 0) continue
            val linePath = Path()
            val fillPath = Path()
            var started = false
            var firstX = 0f
            var lastX = 0f
            var lastY = 0f
            for (i in 0 until n) {
                val v = s.values[i] ?: continue
                val x = if (n == 1) w else w * i / (n - 1).toFloat()
                val ratio = ((v - yMin) / range).coerceIn(0f, 1f)
                val y = h - ratio * h
                if (!started) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, y)
                    firstX = x
                    started = true
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                lastX = x
                lastY = y
            }
            if (!started) continue

            if (s.fill) {
                fillPath.lineTo(lastX, h)
                fillPath.lineTo(firstX, h)
                fillPath.close()
                fillPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    (s.color and 0x00FFFFFF) or 0x55000000,
                    (s.color and 0x00FFFFFF),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(fillPath, fillPaint)
            }

            strokePaint.color = s.color
            strokePaint.strokeWidth = s.strokeDp * density
            canvas.drawPath(linePath, strokePaint)

            // 末端圆点
            fillPaint.shader = null
            fillPaint.color = s.color
            canvas.drawCircle(lastX, lastY, 2.4f * density, fillPaint)
        }
    }
}
