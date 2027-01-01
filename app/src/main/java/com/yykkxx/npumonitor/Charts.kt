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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一条曲线。values 与历史采样点一一对应，null 表示该点无数据。 */
data class ChartSeries(
    val label: String,
    val color: Color,
    val values: List<Float?>
)

/** 绘图前降采样上限：超过该点数按桶平均，避免高频采样时绘制开销过大。 */
private const val MAX_DRAW_POINTS = 320

/** 所有曲线默认只展示最近 2 分钟（滑动窗口：新点进入、旧点从左侧移出）。 */
const val DEFAULT_WINDOW_MS = 120_000L

/** 屏幕坐标点。 */
private data class Pt(val x: Float, val y: Float)

/**
 * Material 3 风格的曲线图卡片：
 * 标题、说明、每条曲线的 当前/峰值/均值，以及折线图。
 *
 * 曲线按**真实时间戳**映射 x 轴（timestamps 与 values 对齐；为空时退化为按索引等距），
 * 因此动态采样率变化时点间距会随采样间隔变化：0.1s 点时距密、500ms/1s 点时距明显拉开。
 * 连线使用单调三次插值（Fritsch–Carlson）平滑，避免逐点直线连接造成的锯齿。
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
    chartHeight: Dp = 150.dp,
    timestamps: List<Long> = emptyList(),
    windowMs: Long = DEFAULT_WINDOW_MS
) {
    val cs = MaterialTheme.colorScheme
    val allValues = series.flatMap { it.values }.filterNotNull()
    val hasData = allValues.isNotEmpty()
    val maxLen = series.maxOfOrNull { it.values.size } ?: 0
    val ts = if (timestamps.isNotEmpty() && timestamps.size == maxLen) timestamps else emptyList()
    val drawSeries = resampleSeries(series, MAX_DRAW_POINTS)
    val drawTs = ts.takeIf { it.isNotEmpty() }?.let { resampleTimestamps(it, MAX_DRAW_POINTS) } ?: emptyList()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val lastTs = ts.lastOrNull()
    val labelStart = if (lastTs != null) timeFmt.format(Date(lastTs - windowMs)) else "最早"
    val labelEnd = if (lastTs != null) timeFmt.format(Date(lastTs)) else "现在"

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
                // ---------- 图例 + 统计（使用原始未降采样的数据） ----------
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
                        drawTimeSeries(
                            series = drawSeries,
                            timestamps = drawTs,
                            yMin = yMin,
                            yMax = yMax,
                            fillPrimary = primaryFill,
                            linePrimaryDp = 2.2f,
                            lineSecondaryDp = 1.5f,
                            showPoints = true,
                            pointRadiusDp = 1.6f,
                            gridRows = 4,
                            gridCols = 4,
                            gridColor = cs.outlineVariant.copy(alpha = 0.55f),
                            gridSoftColor = cs.outlineVariant.copy(alpha = 0.28f),
                            windowMs = windowMs
                        )
                    }
                }

                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.width(42.dp))
                    Text(labelStart, color = cs.onSurfaceVariant, fontSize = 9.sp)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (ts.size >= 2) {
                            "最近 ${(windowMs / 1000L)} 秒 · ${ts.size} 点"
                        } else {
                            "实时"
                        },
                        color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                        fontSize = 9.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Text(labelEnd, color = cs.onSurfaceVariant, fontSize = 9.sp)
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
 * 紧凑版迷你曲线（用于主界面顶部主状态卡），不显示坐标轴与统计。
 * 同样按时间戳映射 x 轴、平滑连线并绘制数据点。
 */
@Composable
fun CompactLineChart(
    series: List<ChartSeries>,
    yMax: Float = 100f,
    yMin: Float = 0f,
    modifier: Modifier = Modifier,
    timestamps: List<Long> = emptyList(),
    windowMs: Long = DEFAULT_WINDOW_MS
) {
    val cs = MaterialTheme.colorScheme
    val hasData = series.flatMap { it.values }.any { it != null }
    val maxLen = series.maxOfOrNull { it.values.size } ?: 0
    val ts = if (timestamps.isNotEmpty() && timestamps.size == maxLen) timestamps else emptyList()
    val drawSeries = resampleSeries(series, 180)
    val drawTs = ts.takeIf { it.isNotEmpty() }?.let { resampleTimestamps(it, 180) } ?: emptyList()

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!hasData) {
            Text(
                "等待采样数据…",
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawTimeSeries(
                    series = drawSeries,
                    timestamps = drawTs,
                    yMin = yMin,
                    yMax = yMax,
                    fillPrimary = true,
                    linePrimaryDp = 2.2f,
                    lineSecondaryDp = 1.3f,
                    showPoints = true,
                    pointRadiusDp = 1.5f,
                    gridRows = 2,
                    gridCols = 4,
                    gridColor = cs.outlineVariant.copy(alpha = 0.45f),
                    gridSoftColor = cs.outlineVariant.copy(alpha = 0.22f),
                    windowMs = windowMs
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 绘图实现
// ---------------------------------------------------------------------------

/**
 * 按真实时间绘制多条曲线：
 *  - x 轴：timestamps 非空且与 values 对齐时按时间比例映射，否则按索引等距；
 *  - 连线：单调三次插值平滑（保留极值、不过冲）；
 *  - null 断开为独立线段，不会跨空隙拉直线；
 *  - 数据点：每个点画小圆点，但屏幕间距小于 pointGap 时自动跳过，避免糊成一条粗线；
 *    因此 0.5s/1s/2s 采样时能看到清晰点列，0.1s/0.2s 采样时以密集点 + 平滑线为主。
 */
private fun DrawScope.drawTimeSeries(
    series: List<ChartSeries>,
    timestamps: List<Long>,
    yMin: Float,
    yMax: Float,
    fillPrimary: Boolean,
    linePrimaryDp: Float,
    lineSecondaryDp: Float,
    showPoints: Boolean,
    pointRadiusDp: Float,
    gridRows: Int,
    gridCols: Int,
    gridColor: Color,
    gridSoftColor: Color,
    windowMs: Long = DEFAULT_WINDOW_MS
) {
    val w = size.width
    val h = size.height
    for (i in 0..gridRows) {
        val y = if (gridRows == 0) 0f else h * i / gridRows
        drawLine(color = gridColor, start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
    }
    for (i in 1 until gridCols) {
        val x = w * i / gridCols
        drawLine(color = gridSoftColor, start = Offset(x, 0f), end = Offset(x, h), strokeWidth = 1f)
    }

    val range = (yMax - yMin).coerceAtLeast(1f)
    val pointGap = 1.8.dp.toPx()

    series.forEachIndexed { index, s ->
        val values = s.values
        val n = values.size
        if (n > 0) {
            val useTime = timestamps.size >= n && n >= 2 && timestamps[n - 1] > timestamps[0]
            // 固定滑动窗口：右边界为最新点时间，左边界 = 右边界 - windowMs；
            // 早于窗口的点直接退出绘制（自然表现为图从右生长、旧点从左移出）。
            val tEnd = if (useTime) timestamps[n - 1] else 0L
            val tStart = if (useTime) tEnd - windowMs else 0L
            val span = windowMs.coerceAtLeast(1L).toFloat()

            fun xOf(i: Int): Float = when {
                useTime -> w * ((timestamps[i] - tStart) / span)
                n == 1 -> w / 2f
                else -> w * i / (n - 1f)
            }

            val primary = index == 0
            val strokeW = (if (primary) linePrimaryDp else lineSecondaryDp).dp.toPx()
            val segment = ArrayList<Pt>()
            var lastDrawnX = -1e9f

            fun flushSegment() {
                if (segment.isEmpty()) return
                if (fillPrimary && primary && segment.size >= 2) {
                    val fill = smoothPath(segment).apply {
                        lineTo(segment.last().x, h)
                        lineTo(segment.first().x, h)
                        close()
                    }
                    drawPath(
                        path = fill,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                s.color.copy(alpha = 0.24f),
                                s.color.copy(alpha = 0.02f)
                            ),
                            startY = 0f,
                            endY = h
                        )
                    )
                }
                drawPath(
                    path = smoothPath(segment),
                    color = s.color,
                    style = Stroke(
                        width = strokeW,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                if (showPoints) {
                    lastDrawnX = -1e9f
                    for (k in segment.indices) {
                        val p = segment[k]
                        val isLast = k == segment.lastIndex
                        if (isLast || p.x - lastDrawnX >= pointGap) {
                            drawCircle(
                                color = s.color,
                                radius = (if (isLast) pointRadiusDp * 1.35f else pointRadiusDp).dp.toPx(),
                                center = Offset(p.x, p.y)
                            )
                            lastDrawnX = p.x
                        }
                    }
                }
                segment.clear()
            }

            for (i in 0 until n) {
                val inWindow = !useTime || timestamps[i] >= tStart
                val v = if (inWindow) values[i] else null
                if (v == null) {
                    flushSegment()
                } else {
                    val ratio = ((v - yMin) / range).coerceIn(0f, 1f)
                    segment.add(Pt(xOf(i).coerceIn(0f, w), h - ratio * h))
                }
            }
            flushSegment()
        }
    }
}

/**
 * 单调三次插值（Fritsch–Carlson）生成平滑路径：
 *  - 每段使用 cubicTo，切线斜率按相邻割线斜率计算并做保单调限制；
 *  - 曲线严格经过每个数据点，不会像 Catmull-Rom 那样过冲产生假峰；
 *  - 控制点 y 限制在画布内。
 */
private fun DrawScope.smoothPath(points: List<Pt>): Path {
    val path = Path()
    val n = points.size
    if (n == 0) return path
    path.moveTo(points[0].x, points[0].y)
    if (n == 1) return path
    val h = size.height
    val dx = FloatArray(n - 1) { points[it + 1].x - points[it].x }
    val dy = FloatArray(n - 1) { points[it + 1].y - points[it].y }
    val delta = FloatArray(n - 1) { i -> if (dx[i] != 0f) dy[i] / dx[i] else 0f }
    val m = FloatArray(n)
    m[0] = delta[0]
    m[n - 1] = delta[n - 2]
    for (i in 1 until n - 1) {
        if (delta[i - 1] * delta[i] <= 0f) {
            m[i] = 0f
        } else {
            val avg = (delta[i - 1] + delta[i]) / 2f
            val lim = 3f * minOf(kotlin.math.abs(delta[i - 1]), kotlin.math.abs(delta[i]))
            m[i] = if (kotlin.math.abs(avg) > lim) (if (avg > 0f) lim else -lim) else avg
        }
    }
    for (i in 0 until n - 1) {
        val x0 = points[i].x
        val y0 = points[i].y
        val x1 = points[i + 1].x
        val y1 = points[i + 1].y
        val seg = x1 - x0
        val c1x = x0 + seg / 3f
        val c1y = (y0 + m[i] * seg / 3f).coerceIn(0f, h)
        val c2x = x1 - seg / 3f
        val c2y = (y1 - m[i + 1] * seg / 3f).coerceIn(0f, h)
        path.cubicTo(c1x, c1y, c2x, c2y, x1, y1)
    }
    return path
}

/** 按桶平均降采样到不超过 [maxPoints] 个点（各序列同步，保持与时间戳对齐）。 */
private fun resampleSeries(series: List<ChartSeries>, maxPoints: Int): List<ChartSeries> {
    val n = series.maxOfOrNull { it.values.size } ?: 0
    if (n <= maxPoints || n == 0) return series
    return series.map { s ->
        val out = ArrayList<Float?>(maxPoints)
        for (b in 0 until maxPoints) {
            val start = (b.toLong() * n / maxPoints).toInt()
            val end = (((b + 1).toLong() * n / maxPoints).toInt()).coerceAtLeast(start + 1).coerceAtMost(n)
            var sum = 0f
            var cnt = 0
            for (i in start until end) {
                val v = s.values.getOrNull(i)
                if (v != null) {
                    sum += v
                    cnt++
                }
            }
            out.add(if (cnt > 0) sum / cnt else null)
        }
        s.copy(values = out)
    }
}

/** 时间戳数组同步降采样（每桶取起始时间，末点保留最后时间戳）。 */
private fun resampleTimestamps(ts: List<Long>, maxPoints: Int): List<Long> {
    if (ts.size <= maxPoints) return ts
    val out = ArrayList<Long>(maxPoints)
    val n = ts.size
    for (b in 0 until maxPoints) {
        out.add(ts[(b.toLong() * n / maxPoints).toInt()])
    }
    out[out.size - 1] = ts.last()
    return out
}
