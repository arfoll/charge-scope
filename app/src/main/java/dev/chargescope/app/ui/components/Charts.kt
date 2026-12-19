/*
 * Charge Scope — USB power and charging monitor
 * Copyright (C) 2026 Brendan Le Foll
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of
 * the GNU General Public License as published by the Free Software Foundation, either version
 * 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package dev.chargescope.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chargescope.app.data.HistoryMetric
import dev.chargescope.app.data.Sample
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.util.formatClockTime
import dev.chargescope.app.util.formatNumber
import kotlin.math.max
import kotlin.math.min

data class ChartSeries(
    val label: String,
    val color: Color,
    val metric: HistoryMetric,
    val dashed: Boolean = false,
    val fill: Boolean = false,
)

/**
 * One chart card: headline value, range summary, optional legend, and a canvas line/area chart.
 * [formatValue] formats the latest/min/max text; [axisDecimals] controls the labels inside the plot.
 */
@Composable
fun HistoryChartCard(
    title: String,
    unit: String,
    samples: List<Sample>,
    series: List<ChartSeries>,
    startMs: Long,
    endMs: Long,
    includeZero: Boolean,
    minSpan: Float,
    axisDecimals: Int,
    formatValue: (Double?) -> String,
    modifier: Modifier = Modifier,
) {
    val primary = series.first()
    val primaryValues = samples.map { it.value(primary.metric) }.filter { it.isFinite() }
    val latest = primaryValues.lastOrNull()
    val minimum = primaryValues.minOrNull()
    val maximum = primaryValues.maxOrNull()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f).padding(top = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2,
                )
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatValue(latest?.toDouble()),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 24.sp,
                                lineHeight = 27.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                        )
                        if (latest != null) {
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = unit,
                                modifier = Modifier.padding(bottom = 3.dp),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                color = TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = if (minimum != null && maximum != null) {
                            "min ${formatValue(minimum.toDouble())} · max ${formatValue(maximum.toDouble())} $unit"
                        } else {
                            "No data in this window"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val legendSeries = series.filter { s -> samples.any { it.value(s.metric).isFinite() } }
            if (legendSeries.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (s in legendSeries) {
                        LegendItem(series = s)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            ChartCanvas(
                samples = samples,
                series = series,
                startMs = startMs,
                endMs = endMs,
                includeZero = includeZero,
                minSpan = minSpan,
                axisDecimals = axisDecimals,
            )
        }
    }
}

@Composable
private fun LegendItem(series: ChartSeries) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(3.dp)
                .background(series.color, RoundedCornerShape(50)),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = series.label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = TextSecondary,
        )
    }
}

@Composable
private fun ChartCanvas(
    samples: List<Sample>,
    series: List<ChartSeries>,
    startMs: Long,
    endMs: Long,
    includeZero: Boolean,
    minSpan: Float,
    axisDecimals: Int,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
        color = TextTertiary,
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp),
    ) {
        val values = samples.flatMap { sample -> series.map { sample.value(it.metric) } }
            .filter { it.isFinite() }
        if (values.isEmpty() || endMs <= startMs) {
            val message = textMeasurer.measure(text = "No data in this window", style = axisStyle)
            drawText(
                textLayoutResult = message,
                topLeft = Offset(
                    x = (size.width - message.size.width) / 2f,
                    y = (size.height - message.size.height) / 2f,
                ),
            )
            return@Canvas
        }

        var low = values.min()
        var high = values.max()
        if (includeZero) {
            low = min(low, 0f)
            high = max(high, 0f)
        }
        if (high - low < minSpan) {
            val mid = (low + high) / 2f
            low = mid - minSpan / 2f
            high = mid + minSpan / 2f
        }
        val pad = (high - low) * 0.10f
        low -= pad
        high += pad

        val left = 40.dp.toPx()
        val right = (size.width - 10.dp.toPx()).coerceAtLeast(left + 1f)
        val top = 6.dp.toPx()
        val bottom = (size.height - 20.dp.toPx()).coerceAtLeast(top + 1f)
        val chartWidth = right - left
        val chartHeight = bottom - top
        val valueSpan = (high - low).coerceAtLeast(0.0001f)
        val timeSpan = (endMs - startMs).coerceAtLeast(1L)

        fun yFor(value: Float): Float =
            bottom - ((value - low) / valueSpan).coerceIn(0f, 1f) * chartHeight

        fun xFor(timestamp: Long): Float =
            left + (timestamp - startMs).coerceIn(0L, timeSpan).toFloat() / timeSpan.toFloat() * chartWidth

        // Horizontal grid and y-axis labels (max, mid, min).
        val gridColor = Hairline.copy(alpha = 0.8f)
        val tickValues = listOf(high, (high + low) / 2f, low)
        val tickY = listOf(top, (top + bottom) / 2f, bottom)
        for (index in tickValues.indices) {
            val y = tickY[index]
            drawLine(
                color = gridColor,
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx(),
            )
            val layout = textMeasurer.measure(
                text = formatNumber(tickValues[index].toDouble(), axisDecimals),
                style = axisStyle,
            )
            val labelY = (y - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height.toFloat())
            drawText(textLayoutResult = layout, topLeft = Offset(0f, labelY))
        }

        // Emphasize the zero line for signed metrics (power and current).
        if (includeZero && low <= 0f && high >= 0f) {
            val zeroY = yFor(0f)
            if (zeroY in top..bottom) {
                drawLine(
                    color = TextTertiary.copy(alpha = 0.6f),
                    start = Offset(left, zeroY),
                    end = Offset(right, zeroY),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }

        // X-axis labels: window start and "Now".
        val startLabel = textMeasurer.measure(text = formatClockTime(startMs), style = axisStyle)
        drawText(
            textLayoutResult = startLabel,
            topLeft = Offset(left, size.height - startLabel.size.height),
        )
        val endLabel = textMeasurer.measure(text = "Now", style = axisStyle)
        drawText(
            textLayoutResult = endLabel,
            topLeft = Offset(right - endLabel.size.width, size.height - endLabel.size.height),
        )

        val strokeWidth = 2.25.dp.toPx()
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx()), 0f)

        series.forEachIndexed { index, chartSeries ->
            // Split into contiguous segments so missing samples and app pauses leave real gaps.
            val segments = ArrayList<List<Offset>>()
            var current = ArrayList<Offset>()
            var lastTimestamp: Long? = null
            for (sample in samples) {
                val value = sample.value(chartSeries.metric)
                if (!value.isFinite()) {
                    if (current.isNotEmpty()) {
                        segments += current
                        current = ArrayList()
                    }
                    lastTimestamp = null
                    continue
                }
                val previous = lastTimestamp
                if (current.isNotEmpty() && previous != null && sample.timestamp - previous > Sample.GAP_BREAK_MS) {
                    segments += current
                    current = ArrayList()
                }
                current.add(Offset(xFor(sample.timestamp), yFor(value)))
                lastTimestamp = sample.timestamp
            }
            if (current.isNotEmpty()) segments += current

            for (segment in segments) {
                if (index == 0 && chartSeries.fill && segment.size >= 2) {
                    val area = Path().apply {
                        moveTo(segment.first().x, bottom)
                        for (point in segment) lineTo(point.x, point.y)
                        lineTo(segment.last().x, bottom)
                        close()
                    }
                    drawPath(
                        path = area,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                chartSeries.color.copy(alpha = 0.25f),
                                chartSeries.color.copy(alpha = 0.0f),
                            ),
                            startY = top,
                            endY = bottom,
                        ),
                    )
                }
                if (segment.size >= 2) {
                    val line = Path().apply {
                        moveTo(segment.first().x, segment.first().y)
                        for (i in 1 until segment.size) lineTo(segment[i].x, segment[i].y)
                    }
                    drawPath(
                        path = line,
                        color = chartSeries.color,
                        style = Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = if (chartSeries.dashed) dashEffect else null,
                        ),
                    )
                } else {
                    drawCircle(
                        color = chartSeries.color,
                        radius = 3.dp.toPx(),
                        center = segment.first(),
                    )
                }
            }

            // Latest point marker for the primary series.
            if (index == 0) {
                segments.lastOrNull()?.lastOrNull()?.let { point ->
                    drawCircle(
                        color = chartSeries.color.copy(alpha = 0.22f),
                        radius = 7.dp.toPx(),
                        center = point,
                    )
                    drawCircle(
                        color = chartSeries.color,
                        radius = 3.25.dp.toPx(),
                        center = point,
                    )
                }
            }
        }
    }
}
