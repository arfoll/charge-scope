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

package dev.chargescope.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.data.HistoryMetric
import dev.chargescope.app.data.HistoryRange
import dev.chargescope.app.data.Sample
import dev.chargescope.app.ui.components.ChartSeries
import dev.chargescope.app.ui.components.HistoryChartCard
import dev.chargescope.app.ui.theme.ChargeGreen
import dev.chargescope.app.ui.theme.ElectricCyan
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Ink
import dev.chargescope.app.ui.theme.InputViolet
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.PanelRaised
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.ui.theme.WarmAmber
import dev.chargescope.app.util.DASH
import dev.chargescope.app.util.formatCurrent
import dev.chargescope.app.util.formatPower
import dev.chargescope.app.util.formatTemperature
import dev.chargescope.app.util.formatVoltage
import kotlin.math.abs

@Composable
fun HistoryScreen(
    snapshot: ChargeSnapshot?,
    samples: List<Sample>,
    modifier: Modifier = Modifier,
) {
    var rangeName by rememberSaveable { mutableStateOf(HistoryRange.FIFTEEN_MINUTES.name) }
    val range = remember(rangeName) {
        runCatching { HistoryRange.valueOf(rangeName) }.getOrDefault(HistoryRange.FIFTEEN_MINUTES)
    }

    val now = snapshot?.timestamp ?: System.currentTimeMillis()
    val lastSampleAt = samples.lastOrNull()?.timestamp ?: now
    val endMs = maxOf(now, lastSampleAt)
    val startMs = endMs - range.millis
    val visible = remember(samples, startMs, endMs) {
        samples.filter { it.timestamp in startMs..endMs }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "controls") {
            HistoryControls(
                range = range,
                onRangeSelected = { rangeName = it.name },
                snapshot = snapshot,
                visible = visible,
            )
        }

        if (visible.isEmpty()) {
            item(key = "empty") {
                HistoryEmptyState(hasOlderHistory = samples.isNotEmpty())
            }
        } else {
            item(key = "power") {
                HistoryChartCard(
                    title = "BATTERY POWER",
                    unit = "W",
                    samples = visible,
                    series = listOf(
                        ChartSeries(
                            label = "Battery power",
                            color = ChargeGreen,
                            metric = HistoryMetric.POWER,
                            fill = true,
                        ),
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    includeZero = true,
                    minSpan = 5f,
                    axisDecimals = 1,
                    formatValue = { formatPower(it) },
                )
            }
            item(key = "voltage") {
                HistoryChartCard(
                    title = "VOLTAGE",
                    unit = "V",
                    samples = visible,
                    series = listOf(
                        ChartSeries(
                            label = "Battery",
                            color = ElectricCyan,
                            metric = HistoryMetric.VOLTAGE,
                            fill = true,
                        ),
                        ChartSeries(
                            label = "Charger input (VBUS)",
                            color = InputViolet,
                            metric = HistoryMetric.INPUT_VOLTAGE,
                            dashed = true,
                        ),
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    includeZero = false,
                    minSpan = 0.4f,
                    axisDecimals = 2,
                    formatValue = { formatVoltage(it) },
                )
            }
            item(key = "current") {
                HistoryChartCard(
                    title = "BATTERY CURRENT",
                    unit = "A",
                    samples = visible,
                    series = listOf(
                        ChartSeries(
                            label = "Battery current",
                            color = WarmAmber,
                            metric = HistoryMetric.CURRENT,
                            fill = true,
                        ),
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    includeZero = true,
                    minSpan = 0.5f,
                    axisDecimals = 2,
                    formatValue = { formatCurrent(it) },
                )
            }
            item(key = "temperature") {
                HistoryChartCard(
                    title = "BATTERY TEMPERATURE",
                    unit = "°C",
                    samples = visible,
                    series = listOf(
                        ChartSeries(
                            label = "Battery temperature",
                            color = WarmAmber,
                            metric = HistoryMetric.TEMPERATURE,
                            fill = true,
                        ),
                    ),
                    startMs = startMs,
                    endMs = endMs,
                    includeZero = false,
                    minSpan = 4f,
                    axisDecimals = 1,
                    formatValue = { formatTemperature(it) },
                )
            }
            item(key = "history-note") {
                Text(
                    text = "One sample every two seconds while Charge Scope is open. History stays on " +
                        "this device and the most recent hour is kept.",
                    modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun HistoryControls(
    range: HistoryRange,
    onRangeSelected: (HistoryRange) -> Unit,
    snapshot: ChargeSnapshot?,
    visible: List<Sample>,
) {
    val powerValues = visible.map { it.batteryPowerW }.filter { it.isFinite() }
    val nowPower: Float? = snapshot?.batteryPowerW?.takeIf { it.isFinite() }?.toFloat()
        ?: powerValues.lastOrNull()
    val peak = powerValues.maxByOrNull { abs(it) }
    val average = if (powerValues.isNotEmpty()) powerValues.average().toFloat() else null

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "HISTORY WINDOW",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                RangeSelector(range = range, onRangeSelected = onRangeSelected)
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryStat(label = "Now", value = formatPower(nowPower?.toDouble()), unit = "W", modifier = Modifier.weight(1f))
                SummaryStat(label = "Peak", value = formatPower(peak?.toDouble()), unit = "W", modifier = Modifier.weight(1f))
                SummaryStat(label = "Avg", value = formatPower(average?.toDouble()), unit = "W", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RangeSelector(
    range: HistoryRange,
    onRangeSelected: (HistoryRange) -> Unit,
) {
    val trackShape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .background(Ink, trackShape)
            .border(1.dp, Hairline, trackShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (option in HistoryRange.entries) {
            val selected = option == range
            val itemShape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .clip(itemShape)
                    .background(if (selected) PanelRaised else Color.Transparent, itemShape)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onRangeSelected(option) },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.2.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) TextPrimary else TextTertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SummaryStat(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = TextTertiary,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 22.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = TextPrimary,
                maxLines = 1,
            )
            if (value != DASH) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    modifier = Modifier.padding(bottom = 2.dp),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    color = TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HistoryEmptyState(hasOlderHistory: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (hasOlderHistory) "No samples in this window" else "No history yet",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (hasOlderHistory) {
                    "Older samples are outside the selected window. Pick a longer window or wait for the next reading."
                } else {
                    "Keep Charge Scope open while charging. It records one sample every two seconds and keeps the most recent hour on this device."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
