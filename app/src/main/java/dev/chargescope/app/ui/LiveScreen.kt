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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.ui.components.MetricSection
import dev.chargescope.app.ui.components.MetricUi
import dev.chargescope.app.ui.components.PowerHero
import dev.chargescope.app.ui.components.ProtocolCard
import dev.chargescope.app.ui.components.UsbDataCard
import dev.chargescope.app.ui.theme.AlertCoral
import dev.chargescope.app.ui.theme.ChargeGreen
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.ui.theme.WarmAmber
import dev.chargescope.app.util.DASH
import dev.chargescope.app.util.formatCurrent
import dev.chargescope.app.util.formatEnergyWh
import dev.chargescope.app.util.formatInteger
import dev.chargescope.app.util.formatMah
import dev.chargescope.app.util.formatMinutes
import dev.chargescope.app.util.formatPercent
import dev.chargescope.app.util.formatPower
import dev.chargescope.app.util.formatTemperature
import dev.chargescope.app.util.formatVoltage

@Composable
fun LiveScreen(
    snapshot: ChargeSnapshot?,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (snapshot == null) {
        Box(
            modifier = modifier.fillMaxSize().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = ChargeGreen,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Reading battery…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "hero") {
            PowerHero(snapshot = snapshot)
        }
        item(key = "protocol") {
            ProtocolCard(snapshot = snapshot, onClick = onOpenAbout)
        }
        item(key = "usbdata") {
            UsbDataCard(usbData = snapshot.usbData)
        }
        item(key = "battery") {
            MetricSection(title = "Battery", metrics = batteryMetrics(snapshot))
        }
        item(key = "input") {
            MetricSection(title = "USB input", metrics = inputMetrics(snapshot))
        }
        item(key = "details") {
            MetricSection(title = "System & details", metrics = detailMetrics(snapshot))
        }
        item(key = "note") {
            Text(
                text = "Battery power is measured at the cell (voltage × current), not at the wall. " +
                    "Charger-side values and protocol hints come from kernel power_supply nodes " +
                    "and are only shown when your device exposes them.",
                modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

private fun batteryMetrics(s: ChargeSnapshot): List<MetricUi> {
    val current = s.batteryCurrentA
    val temp = s.batteryTempC
    val tempColor = when {
        temp == null -> TextPrimary
        temp >= 45.0 -> AlertCoral
        temp >= 40.0 -> WarmAmber
        else -> TextPrimary
    }
    val chargeCaption = s.chargeCounterMah?.let { "${formatMah(it)} mAh remaining" } ?: "State of charge"

    return listOf(
        MetricUi(
            label = "Voltage",
            value = formatVoltage(s.batteryVoltageV),
            unit = "V",
            caption = if (s.batteryVoltageV == null) "Not reported" else "Cell voltage",
        ),
        MetricUi(
            label = "Current",
            value = formatCurrent(current),
            unit = "A",
            caption = when {
                current == null -> "Not reported"
                current < -0.0005 -> "Out of battery"
                current > 0.0005 -> "Into battery"
                else -> "No net current"
            },
        ),
        MetricUi(
            label = "Level",
            value = formatPercent(s.batteryLevelPercent),
            unit = "%",
            caption = chargeCaption,
        ),
        MetricUi(
            label = "Temperature",
            value = formatTemperature(temp),
            unit = "°C",
            caption = if (temp == null) "Not reported" else "Battery temperature",
            valueColor = tempColor,
        ),
        MetricUi(
            label = "Time to full",
            value = formatMinutes(s.timeToFullMinutes),
            caption = if (s.timeToFullMinutes == null) "Not reported" else "System estimate",
        ),
        MetricUi(
            label = "Average current",
            value = formatCurrent(s.averageCurrentA),
            unit = "A",
            caption = if (s.averageCurrentA == null) "Not reported" else "Fuel-gauge average",
        ),
    )
}

private fun inputMetrics(s: ChargeSnapshot): List<MetricUi> {
    val maxPower = s.chargerMaxPowerW
    val maxVoltage = s.chargerMaxVoltageV
    val maxCurrent = s.chargerMaxCurrentA

    val limitMetric = when {
        maxPower != null && maxVoltage != null && maxCurrent != null -> MetricUi(
            label = "Reported limit",
            value = formatPower(maxPower),
            unit = "W",
            caption = "${formatVoltage(maxVoltage)} V × ${formatCurrent(maxCurrent)} A max",
        )
        maxVoltage != null -> MetricUi(
            label = "Reported limit",
            value = formatVoltage(maxVoltage),
            unit = "V",
            caption = "Charger voltage limit",
        )
        maxCurrent != null -> MetricUi(
            label = "Reported limit",
            value = formatCurrent(maxCurrent),
            unit = "A",
            caption = "Charger current limit",
        )
        else -> MetricUi(
            label = "Reported limit",
            value = DASH,
            caption = "Not reported",
        )
    }

    return listOf(
        MetricUi(
            label = "Charger voltage",
            value = formatVoltage(s.inputVoltageV),
            unit = "V",
            caption = if (s.inputVoltageV == null) "Not exposed" else "VBUS at charger IC",
        ),
        MetricUi(
            label = "Charger current",
            value = formatCurrent(s.inputCurrentA),
            unit = "A",
            caption = if (s.inputCurrentA == null) "Not exposed" else "Drawn from charger",
        ),
        MetricUi(
            label = "Input power",
            value = formatPower(s.inputPowerW),
            unit = "W",
            caption = if (s.inputPowerW == null) "Not exposed" else "VBUS × input current",
        ),
        limitMetric,
        MetricUi(
            label = "Input current limit",
            value = formatCurrent(s.inputCurrentLimitA),
            unit = "A",
            caption = if (s.inputCurrentLimitA == null) "Not exposed" else "Kernel current limit",
        ),
        MetricUi(
            label = "Input power limit",
            value = formatPower(s.inputPowerLimitW),
            unit = "W",
            caption = if (s.inputPowerLimitW == null) "Not exposed" else "Kernel power limit",
        ),
    )
}

private fun detailMetrics(s: ChargeSnapshot): List<MetricUi> = listOf(
    MetricUi(
        label = "Charge status",
        value = s.status.label,
        caption = "Android battery status",
    ),
    MetricUi(
        label = "Power source",
        value = s.power.label,
        caption = "Android plug type",
    ),
    MetricUi(
        label = "Health",
        value = s.health ?: DASH,
        caption = if (s.health == null) "Not reported" else "System battery health",
    ),
    MetricUi(
        label = "Technology",
        value = s.technology ?: DASH,
        caption = if (s.technology == null) "Not reported" else "Battery chemistry",
    ),
    MetricUi(
        label = "Cycle count",
        value = formatInteger(s.cycleCount),
        caption = if (s.cycleCount == null) "Not reported" else "Charge cycles",
    ),
    MetricUi(
        label = "Remaining energy",
        value = formatEnergyWh(s.remainingEnergyWh),
        unit = "Wh",
        caption = if (s.remainingEnergyWh == null) "Not reported" else "Fuel-gauge energy",
    ),
    MetricUi(
        label = "Charge counter",
        value = formatMah(s.chargeCounterMah),
        unit = "mAh",
        caption = if (s.chargeCounterMah == null) "Not reported" else "Remaining charge",
    ),
)
