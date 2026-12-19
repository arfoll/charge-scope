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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.data.EstimateLevel
import dev.chargescope.app.data.NegotiatedProtocol
import dev.chargescope.app.data.ProtocolInfo
import dev.chargescope.app.data.ProtocolState
import dev.chargescope.app.ui.theme.ChargeGreen
import dev.chargescope.app.ui.theme.ElectricCyan
import dev.chargescope.app.ui.theme.FullBlue
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.PanelRaised
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.ui.theme.WarmAmber
import dev.chargescope.app.util.DASH
import dev.chargescope.app.util.HeadlineState
import dev.chargescope.app.util.formatPower
import dev.chargescope.app.util.headlineState
import dev.chargescope.app.util.powerSubtitle
import dev.chargescope.app.util.shortLabelUpper
import java.util.Locale

private fun accentFor(state: HeadlineState): Color = when (state) {
    HeadlineState.CHARGING -> ChargeGreen
    HeadlineState.FULL -> FullBlue
    HeadlineState.NOT_CHARGING, HeadlineState.CHARGER_CONNECTED -> WarmAmber
    HeadlineState.DISCHARGING -> ElectricCyan
    HeadlineState.ON_BATTERY -> TextSecondary
    HeadlineState.UNKNOWN -> TextTertiary
}

/**
 * The single big number on the Live pane: net battery power, plus the charging state and the
 * detected plug source. A subtle radial tint reflects the current state without adding chrome.
 */
@Composable
fun PowerHero(snapshot: ChargeSnapshot?, modifier: Modifier = Modifier) {
    val state = snapshot?.headlineState() ?: HeadlineState.UNKNOWN
    val accent = accentFor(state)
    val shape = RoundedCornerShape(28.dp)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Panel,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.24f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.20f), Color.Transparent),
                            center = Offset(size.width * 0.94f, 0f),
                            radius = size.width * 0.92f,
                        ),
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(label = state.label, accent = accent)
                    Spacer(Modifier.weight(1f))
                    SourceChip(label = snapshot?.power?.shortLabelUpper() ?: DASH)
                }

                Spacer(Modifier.height(22.dp))

                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatPower(snapshot?.batteryPowerW),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 68.sp,
                            lineHeight = 68.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = (-2.5).sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "W",
                        modifier = Modifier.padding(bottom = 10.dp),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = TextSecondary,
                    )
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    text = snapshot?.powerSubtitle() ?: "waiting for voltage and current",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(label: String, accent: Color) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .background(accent.copy(alpha = 0.12f), shape)
            .border(1.dp, accent.copy(alpha = 0.28f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(accent, CircleShape),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp),
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun SourceChip(label: String) {
    val shape = RoundedCornerShape(50)
    Text(
        text = label,
        modifier = Modifier
            .background(PanelRaised.copy(alpha = 0.86f), shape)
            .border(1.dp, Hairline, shape)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp),
        color = TextSecondary,
        maxLines = 1,
    )
}

/**
 * Charging protocol card: overall negotiated mode plus explicit PPS / Quick Charge / USB PD
 * cells. It only claims a protocol when the kernel exposed evidence; otherwise it says so.
 */
@Composable
fun ProtocolCard(
    snapshot: ChargeSnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val protocol = snapshot?.protocol ?: ProtocolInfo()
    val wired = snapshot?.power?.hasWired == true
    val direct = wired && protocol.negotiated != NegotiatedProtocol.UNKNOWN
    val estimate = if (wired) protocol.estimate else null
    val estimatedMode = !direct && estimate != null

    val headline = when {
        snapshot == null -> DASH
        !snapshot.isPluggedIn -> "No cable"
        snapshot.power.isWirelessOrDock -> snapshot.power.label
        direct -> protocol.negotiatedLabel
        estimatedMode -> "EST. ${estimate.headline.uppercase(Locale.ROOT)}"
        else -> "Not reported"
    }

    val note = when {
        snapshot == null -> "Reading charger negotiation…"
        !snapshot.isPluggedIn -> "Connect a USB charger to inspect PPS, Quick Charge and USB PD."
        snapshot.power.isWirelessOrDock ->
            "${snapshot.power.label} charging — USB fast-charge protocols do not apply."
        estimatedMode -> "Estimated, not read: ${estimate.summary}"
        protocol.summary != null -> protocol.summary
        protocol.hasProtocolData ->
            "Kernel nodes are readable, but the active charger protocol was not identified."
        else ->
            "Not exposed by this device. Android has no public API for PPS, Quick Charge or USB PD mode."
    }

    val chipColor = when {
        direct -> ChargeGreen
        estimatedMode -> WarmAmber
        else -> TextTertiary
    }
    val chipFill = when {
        direct -> ChargeGreen.copy(alpha = 0.12f)
        estimatedMode -> WarmAmber.copy(alpha = 0.12f)
        else -> PanelRaised
    }
    val chipStroke = when {
        direct -> ChargeGreen.copy(alpha = 0.28f)
        estimatedMode -> WarmAmber.copy(alpha = 0.28f)
        else -> Hairline
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CHARGING PROTOCOL",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                val chipShape = RoundedCornerShape(50)
                Text(
                    text = headline,
                    modifier = Modifier
                        .background(chipFill, chipShape)
                        .border(1.dp, chipStroke, chipShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                    color = chipColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (estimatedMode) {
                    EstimatedProtocolCell(
                        title = "PPS",
                        level = estimate.pps,
                        modifier = Modifier.weight(1f),
                    )
                    ProtocolDivider()
                    EstimatedProtocolCell(
                        title = "Quick Charge",
                        level = estimate.qc,
                        modifier = Modifier.weight(1f),
                    )
                    ProtocolDivider()
                    EstimatedProtocolCell(
                        title = "USB PD",
                        level = estimate.pd,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ProtocolCell(
                        title = "PPS",
                        state = protocol.pps,
                        modifier = Modifier.weight(1f),
                    )
                    ProtocolDivider()
                    ProtocolCell(
                        title = "Quick Charge",
                        state = protocol.qc,
                        modifier = Modifier.weight(1f),
                    )
                    ProtocolDivider()
                    ProtocolCell(
                        title = "USB PD",
                        state = protocol.pd,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun ProtocolDivider() {
    VerticalDivider(
        modifier = Modifier.height(42.dp),
        color = Hairline.copy(alpha = 0.8f),
        thickness = 1.dp,
    )
}

@Composable
private fun ProtocolCell(
    title: String,
    state: ProtocolState,
    modifier: Modifier = Modifier,
) {
    val valueColor = when (state) {
        ProtocolState.ACTIVE -> ChargeGreen
        ProtocolState.INACTIVE -> TextSecondary
        ProtocolState.UNKNOWN -> TextTertiary
    }
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 0.5.sp,
            ),
            color = TextSecondary,
            maxLines = 1,
        )
        Text(
            text = when (state) {
                ProtocolState.ACTIVE -> "Active"
                ProtocolState.INACTIVE -> "Not active"
                ProtocolState.UNKNOWN -> "Not reported"
            },
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (state == ProtocolState.ACTIVE) FontWeight.Bold else FontWeight.Medium,
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun EstimatedProtocolCell(
    title: String,
    level: EstimateLevel,
    modifier: Modifier = Modifier,
) {
    val valueColor = when (level) {
        EstimateLevel.LIKELY -> WarmAmber
        EstimateLevel.POSSIBLE -> TextSecondary
        EstimateLevel.UNLIKELY -> TextTertiary
    }
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 0.5.sp,
            ),
            color = TextSecondary,
            maxLines = 1,
        )
        Text(
            text = level.label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (level == EstimateLevel.LIKELY) FontWeight.Bold else FontWeight.Medium,
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}
