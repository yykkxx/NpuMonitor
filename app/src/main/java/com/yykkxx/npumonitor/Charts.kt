package com.yykkxx.npumonitor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** 一条曲线。values 与历史采样点一一对应，null 表示该点无数据。 */
data class ChartSeries(
    val label: String,
    val color: Color,
    val values: List<Float?>
)

/**
 * Material 3 风格的曲线图卡片：
 * 标题、说明、每条曲线的 当前/峰值/均值，以及折线图。
 *
 * 注意：Compose 中禁止在可组合 lambda 内使用提前 return（会破坏 SlotTable 分组），
 * 因此“无数据”与“有数据”两种情况用 if/else 完整包裹。
 */
@Composable
fun LineChartCard(
    title: String,
    subtitle: String,
    series: List<ChartSeries>,
    yMax: Float,
    yMin: Float = 0f,
    unit: String = "%",
    decimals: Int = 0,
    primaryFill: Boolean = true,
    extraLine: String? = null,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 150.dp
) {
    val cs = MaterialTheme.colorScheme
    val allValues = series.flatMap { it.values }.filterNotNull()
    val hasData = allValues.isNotEmpty()

    fun fmt(v: Float?): String {
        if (v == null) return "—"
        return if (decimals <= 0) {
            "${v.toInt()}$unit"
        } else {
            String.format(Locale.US, "%.${decimals}f%s", v, unit)
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerLow),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        subtitle,
                        color = cs.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
                if (extraLine != null) {
                    Text(
                        extraLine,
                        color = cs.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (!hasData) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "等待采样数据…",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            } else {
                // ---------- 图例 + 统计 ----------
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    series.forEach { s ->
                        val vals = s.values.filterNotNull()
                        val current = s.values.lastOrNull { it != null }
                        val peak = vals.maxOrNull()
                        val avg = if (vals.isEmpty()) null else vals.average().toFloat()
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(s.color, CircleShape)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    s.label,
                                    color = cs.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                fmt(current),
                                color = cs.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                "峰 ${fmt(peak)} · 均 ${fmt(avg)}",
                                color = cs.onSurfaceVariant,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ---------- 图表主体 ----------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(chartHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.width(36.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(fmt(yMax), color = cs.onSurfaceVariant, fontSize = 9.sp, maxLines = 1)
                        Text(
                            fmt((yMax + yMin) / 2f),
                            color = cs.onSurfaceVariant,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                        Text(fmt(yMin), color = cs.onSurfaceVariant, fontSize = 9.sp, maxLines = 1)
                    }
                    Spacer(Modifier.width(6.dp))
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(chartHeight)
                    ) {
                        val grid = cs.outlineVariant.copy(alpha = 0.55f)
                        val gridSoft = cs.outlineVariant.copy(alpha = 0.28f)
                        for (i in 0..4) {
                            val y = size.height * i / 4f
                            drawLine(
                                color = grid,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f
                            )
                        }
                        for (i in 0..4) {
                            val x = size.width * i / 4f
                            drawLine(
                                color = gridSoft,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1f
                            )
                        }

                        val range = (yMax - yMin).coerceAtLeast(1f)
                        val n = series.maxOfOrNull { it.values.size }?.coerceAtLeast(1) ?: 1

                        series.forEachIndexed { index, s ->
                            val values = s.values
                            if (values.isNotEmpty()) {
                                val linePath = Path()
                                val fillPath = Path()
                                var started = false
                                var firstX = 0f
                                var lastX = 0f
                                var lastY = 0f
                                for (i in values.indices) {
                                    val v = values[i]
                                    if (v != null) {
                                        val x = if (n <= 1) size.width / 2f else size.width * i / (n - 1).toFloat()
                                        val ratio = ((v - yMin) / range).coerceIn(0f, 1f)
                                        val y = size.height - ratio * size.height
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
                                }
                                if (started) {
                                    if (primaryFill && index == 0) {
                                        fillPath.lineTo(lastX, size.height)
                                        fillPath.lineTo(firstX, size.height)
                                        fillPath.close()
                                        drawPath(
                                            path = fillPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    s.color.copy(alpha = 0.24f),
                                                    s.color.copy(alpha = 0.02f)
                                                ),
                                                startY = 0f,
                                                endY = size.height
                                            )
                                        )
                                    }
                                    drawPath(
                                        path = linePath,
                                        color = s.color,
                                        style = Stroke(
                                            width = (if (index == 0) 2.2f else 1.5f).dp.toPx(),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                    drawCircle(
                                        color = s.color,
                                        radius = 2.6.dp.toPx(),
                                        center = Offset(lastX, lastY)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.width(42.dp))
                    Text("最早", color = cs.onSurfaceVariant, fontSize = 9.sp)
                    Spacer(Modifier.weight(1f))
                    Text("现在", color = cs.onSurfaceVariant, fontSize = 9.sp)
                }
            }
        }
    }
}

/** 把任意历史序列转为 ChartSeries 的辅助函数。 */
fun historySeries(
    history: List<HistoryPoint>,
    label: String,
    color: Color,
    selector: (HistoryPoint) -> Float?
): ChartSeries {
    return ChartSeries(label = label, color = color, values = history.map { selector(it) })
}

/**
 * 紧凑版迷你曲线（用于主界面顶部 NPU 卡片 / 悬浮窗风格），不显示坐标轴与统计。
 */
@Composable
fun CompactLineChart(
    series: List<ChartSeries>,
    yMax: Float = 100f,
    yMin: Float = 0f,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val hasData = series.flatMap { it.values }.any { it != null }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!hasData) {
            Text(
                "等待采样数据…",
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val grid = cs.outlineVariant.copy(alpha = 0.45f)
                for (i in 0..2) {
                    val y = size.height * i / 2f
                    drawLine(
                        color = grid,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }
                for (i in 0..4) {
                    val x = size.width * i / 4f
                    drawLine(
                        color = grid.copy(alpha = 0.25f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f
                    )
                }

                val range = (yMax - yMin).coerceAtLeast(1f)
                val n = series.maxOfOrNull { it.values.size }?.coerceAtLeast(1) ?: 1
                series.forEachIndexed { index, s ->
                    val values = s.values
                    val linePath = Path()
                    val fillPath = Path()
                    var started = false
                    var firstX = 0f
                    var lastX = 0f
                    var lastY = 0f
                    for (i in values.indices) {
                        val v = values[i]
                        if (v != null) {
                            val x = if (n <= 1) size.width / 2f else size.width * i / (n - 1).toFloat()
                            val ratio = ((v - yMin) / range).coerceIn(0f, 1f)
                            val y = size.height - ratio * size.height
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
                    }
                    if (started) {
                        if (index == 0) {
                            fillPath.lineTo(lastX, size.height)
                            fillPath.lineTo(firstX, size.height)
                            fillPath.close()
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        s.color.copy(alpha = 0.28f),
                                        s.color.copy(alpha = 0.02f)
                                    ),
                                    startY = 0f,
                                    endY = size.height
                                )
                            )
                        }
                        drawPath(
                            path = linePath,
                            color = s.color,
                            style = Stroke(
                                width = (if (index == 0) 2.2f else 1.3f).dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                        drawCircle(
                            color = s.color,
                            radius = 2.4.dp.toPx(),
                            center = Offset(lastX, lastY)
                        )
                    }
                }
            }
        }
    }
}
