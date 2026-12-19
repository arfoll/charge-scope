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

package dev.chargescope.app.util

import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.data.ChargeStatus
import dev.chargescope.app.data.PowerConnection
import dev.chargescope.app.data.ProtocolState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

const val DASH = "—"
const val MINUS = "−"

/**
 * Format a number with a fixed number of decimals, a true minus sign and no negative zero.
 * Positive values are shown without a plus sign.
 */
fun formatNumber(value: Double, decimals: Int): String {
    if (!value.isFinite()) return DASH
    val limit = 0.5 * Math.pow(10.0, -decimals.toDouble())
    val negative = value < -limit
    var body = String.format(Locale.US, "%.${decimals}f", abs(value))
    if (body.startsWith("-")) body = body.substring(1) // guard against unexpected -0
    return if (negative && body.any { it in '1'..'9' }) "$MINUS$body" else body
}

fun formatVoltage(volts: Double?): String = volts?.let { formatNumber(it, 2) } ?: DASH

fun formatCurrent(amps: Double?): String = amps?.let { formatNumber(it, 2) } ?: DASH

/** Power gets an extra decimal only for very small nonzero readings, so 0.04 W does not read 0.0. */
fun formatPower(watts: Double?): String {
    if (watts == null || !watts.isFinite()) return DASH
    val magnitude = abs(watts)
    return if (magnitude in 0.0005..0.0995) formatNumber(watts, 2) else formatNumber(watts, 1)
}

fun formatTemperature(celsius: Double?): String = celsius?.let { formatNumber(it, 1) } ?: DASH

fun formatPercent(percent: Int?): String = percent?.toString() ?: DASH

fun formatMinutes(minutes: Long?): String {
    if (minutes == null || minutes < 0) return DASH
    if (minutes == 0L) return "<1 min"
    val hours = minutes / 60
    val mins = minutes % 60
    return when {
        hours >= 24 -> "${hours / 24} d ${hours % 24} h"
        hours > 0 -> "$hours h $mins m"
        else -> "$mins min"
    }
}

fun formatMah(milliampHours: Double?): String {
    if (milliampHours == null || !milliampHours.isFinite()) return DASH
    return if (abs(milliampHours) >= 1000.0) {
        String.format(Locale.US, "%,.0f", milliampHours)
    } else {
        formatNumber(milliampHours, 1)
    }
}

fun formatEnergyWh(wattHours: Double?): String {
    if (wattHours == null || !wattHours.isFinite()) return DASH
    return if (abs(wattHours) < 10.0) formatNumber(wattHours, 2) else formatNumber(wattHours, 1)
}

fun formatInteger(value: Int?): String = value?.let { String.format(Locale.US, "%,d", it) } ?: DASH

fun formatClockTime(timestampMillis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMillis))

/** Short labels for the three protocol indicator cells. */
fun protocolStateLabel(state: ProtocolState): String = when (state) {
    ProtocolState.ACTIVE -> "Active"
    ProtocolState.INACTIVE -> "Not active"
    ProtocolState.UNKNOWN -> "Not reported"
}

/** A concise status line for the power hero, using the system's charging state. */
enum class HeadlineState(val label: String) {
    CHARGING("CHARGING"),
    FULL("FULL"),
    NOT_CHARGING("NOT CHARGING"),
    DISCHARGING("DISCHARGING"),
    ON_BATTERY("ON BATTERY"),
    CHARGER_CONNECTED("CHARGER CONNECTED"),
    UNKNOWN("UNKNOWN"),
}

fun ChargeSnapshot.headlineState(): HeadlineState = when {
    isPluggedIn && status == ChargeStatus.CHARGING -> HeadlineState.CHARGING
    isPluggedIn && status == ChargeStatus.FULL -> HeadlineState.FULL
    isPluggedIn && status == ChargeStatus.NOT_CHARGING -> HeadlineState.NOT_CHARGING
    isPluggedIn && status == ChargeStatus.DISCHARGING -> HeadlineState.DISCHARGING
    !isPluggedIn && status == ChargeStatus.CHARGING -> HeadlineState.CHARGING
    !isPluggedIn && status == ChargeStatus.FULL -> HeadlineState.ON_BATTERY
    !isPluggedIn -> HeadlineState.ON_BATTERY
    isPluggedIn -> HeadlineState.CHARGER_CONNECTED
    else -> HeadlineState.UNKNOWN
}

/** The small "into the battery · 8.93 V × 2.94 A" line under the hero number. */
fun ChargeSnapshot.powerSubtitle(): String {
    val power = batteryPowerW
    val direction = when {
        power == null -> "waiting for voltage and current"
        power < -0.0005 -> "drawn from the battery"
        headlineState() == HeadlineState.ON_BATTERY -> "drawn from the battery"
        else -> "into the battery"
    }
    val voltage = batteryVoltageV
    val current = batteryCurrentA
    if (voltage == null || current == null) return direction
    return "$direction · ${formatVoltage(voltage)} V × ${formatCurrent(current)} A"
}

fun PowerConnection.shortLabelUpper(): String = when {
    !isPluggedIn -> "NO CABLE"
    else -> label.uppercase(Locale.ROOT)
}

/** Uppercase label used by the plug chip, independent of locale-sensitive casing. */
fun String.upperEnglish(): String = uppercase(Locale.ROOT)
