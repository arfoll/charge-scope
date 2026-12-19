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

package dev.chargescope.app.data

import kotlin.math.abs

/** Battery charge status as reported by Android's BatteryManager. */
enum class ChargeStatus(val label: String) {
    CHARGING("Charging"),
    DISCHARGING("Discharging"),
    FULL("Full"),
    NOT_CHARGING("Not charging"),
    UNKNOWN("Unknown"),
}

enum class PlugType {
    AC,
    USB,
    WIRELESS,
    DOCK,
    UNKNOWN,
}

/**
 * The power sources reported in BatteryManager.EXTRA_PLUGGED. The extra is a bit mask, so
 * more than one source can theoretically be present at once.
 */
data class PowerConnection(val types: Set<PlugType> = emptySet()) {
    val isPluggedIn: Boolean get() = types.isNotEmpty()

    val hasWired: Boolean get() = PlugType.USB in types || PlugType.AC in types

    /** Wireless / dock charging does not use USB fast-charge negotiation. */
    val isWirelessOrDock: Boolean
        get() = isPluggedIn && !hasWired && (PlugType.WIRELESS in types || PlugType.DOCK in types)

    /** A short, human-readable label for the connected source. */
    val label: String
        get() = ORDER.filter { it in types }
            .joinToString(" + ") { type ->
                when (type) {
                    PlugType.USB -> "USB"
                    PlugType.AC -> "AC"
                    PlugType.WIRELESS -> "Wireless"
                    PlugType.DOCK -> "Dock"
                    PlugType.UNKNOWN -> "Other"
                }
            }
            .ifEmpty { "None" }

    companion object {
        val NONE = PowerConnection(emptySet())

        private val ORDER = listOf(
            PlugType.USB,
            PlugType.AC,
            PlugType.WIRELESS,
            PlugType.DOCK,
            PlugType.UNKNOWN,
        )

        /** Decode BatteryManager.EXTRA_PLUGGED (0, 1, 2, 4, 8 or a combination of bits). */
        fun fromPluggedExtra(value: Int): PowerConnection {
            val types = buildSet {
                if (value and 1 != 0) add(PlugType.AC)
                if (value and 2 != 0) add(PlugType.USB)
                if (value and 4 != 0) add(PlugType.WIRELESS)
                if (value and 8 != 0) add(PlugType.DOCK)
                if (value != 0 && value and 15 == 0) add(PlugType.UNKNOWN)
            }
            return PowerConnection(types)
        }
    }
}

/**
 * One complete reading of the battery and charger. All values are nullable because Android
 * devices vary widely in which fuel-gauge and charger properties they publish.
 *
 * Sign convention: battery current and power are positive when energy is entering the battery
 * and negative when it is leaving the battery. Input (charger) values are always positive.
 */
data class ChargeSnapshot(
    val timestamp: Long,
    val status: ChargeStatus,
    val power: PowerConnection,
    val batteryLevelPercent: Int?,
    val batteryVoltageV: Double?,
    val batteryCurrentA: Double?,
    val batteryPowerW: Double?,
    val batteryTempC: Double?,
    val health: String?,
    val technology: String?,
    val chargeCounterMah: Double?,
    val remainingEnergyWh: Double?,
    val averageCurrentA: Double?,
    val timeToFullMinutes: Long?,
    val cycleCount: Int?,
    /** Maximum voltage the charger/system currently reports, not a measured VBUS value. */
    val chargerMaxVoltageV: Double?,
    /** Maximum current the charger/system currently reports, not a measured input current. */
    val chargerMaxCurrentA: Double?,
    /** VBUS voltage measured by the charger IC, when the kernel exposes it. */
    val inputVoltageV: Double?,
    /** Current drawn from the charger, when the kernel exposes it. */
    val inputCurrentA: Double?,
    /** VBUS × input current, when both are exposed. */
    val inputPowerW: Double?,
    /** Kernel input current limit (a configured limit, not the negotiated contract). */
    val inputCurrentLimitA: Double?,
    /** Kernel input power limit (a configured limit, not measured power). */
    val inputPowerLimitW: Double?,
    val protocol: ProtocolInfo = ProtocolInfo(),
    /** Data-side USB state (mode/functions, role, link speed when the kernel allows reading it). */
    val usbData: UsbDataInfo = UsbDataInfo(),
) {
    val isPluggedIn: Boolean get() = power.isPluggedIn

    val chargerMaxPowerW: Double?
        get() {
            val voltage = chargerMaxVoltageV ?: return null
            val current = chargerMaxCurrentA ?: return null
            return voltage * current
        }

    /**
     * Negate battery-side current and power. Some ROMs report current with the opposite sign
     * from Android's documented convention; this is an opt-in correction.
     */
    fun withInvertedPolarity(inverted: Boolean): ChargeSnapshot {
        if (!inverted) return this
        return copy(
            batteryCurrentA = batteryCurrentA?.negatedZeroSafe(),
            batteryPowerW = batteryPowerW?.negatedZeroSafe(),
            averageCurrentA = averageCurrentA?.negatedZeroSafe(),
        )
    }

    fun toSample(): Sample = Sample(
        timestamp = timestamp,
        batteryPowerW = batteryPowerW.toSampleFloat(),
        batteryVoltageV = batteryVoltageV.toSampleFloat(),
        batteryCurrentA = batteryCurrentA.toSampleFloat(),
        batteryTempC = batteryTempC.toSampleFloat(),
        inputVoltageV = inputVoltageV.toSampleFloat(),
        inputCurrentA = inputCurrentA.toSampleFloat(),
        inputPowerW = inputPowerW.toSampleFloat(),
        batteryLevelPercent = batteryLevelPercent?.toFloat() ?: Float.NaN,
        charging = status == ChargeStatus.CHARGING && isPluggedIn,
    )
}

/** True when the system says power is flowing into the battery. */
val ChargeSnapshot.isEffectivelyCharging: Boolean
    get() = isPluggedIn && status == ChargeStatus.CHARGING

/**
 * A compact, persistable history point. Missing values are stored as NaN so that the history
 * file stays a fixed-size binary record and charts can break their lines at gaps.
 */
data class Sample(
    val timestamp: Long,
    val batteryPowerW: Float,
    val batteryVoltageV: Float,
    val batteryCurrentA: Float,
    val batteryTempC: Float,
    val inputVoltageV: Float,
    val inputCurrentA: Float,
    val inputPowerW: Float,
    val batteryLevelPercent: Float,
    val charging: Boolean,
) {
    fun withInvertedPolarity(inverted: Boolean): Sample {
        if (!inverted) return this
        return copy(
            batteryPowerW = negateSampleValue(batteryPowerW),
            batteryCurrentA = negateSampleValue(batteryCurrentA),
        )
    }

    fun value(metric: HistoryMetric): Float = when (metric) {
        HistoryMetric.POWER -> batteryPowerW
        HistoryMetric.VOLTAGE -> batteryVoltageV
        HistoryMetric.INPUT_VOLTAGE -> inputVoltageV
        HistoryMetric.CURRENT -> batteryCurrentA
        HistoryMetric.TEMPERATURE -> batteryTempC
    }

    companion object {
        const val MAX_MILLIS = 3_600_000L // one hour of history at one sample every two seconds
        const val SAMPLE_INTERVAL_MS = 2_000L
        const val MAX_SAMPLES = (MAX_MILLIS / SAMPLE_INTERVAL_MS).toInt()
        const val GAP_BREAK_MS = 15_000L
    }
}

enum class HistoryMetric {
    POWER,
    VOLTAGE,
    INPUT_VOLTAGE,
    CURRENT,
    TEMPERATURE,
}

enum class HistoryRange(val label: String, val millis: Long) {
    FIVE_MINUTES("5m", 300_000L),
    FIFTEEN_MINUTES("15m", 900_000L),
    ONE_HOUR("1h", 3_600_000L),
}

internal fun Double.negatedZeroSafe(): Double = if (this == 0.0) 0.0 else -this

internal fun negateSampleValue(value: Float): Float = if (value == 0f || value.isNaN()) value else -value

private fun Double?.toSampleFloat(): Float = this?.toFloat() ?: Float.NaN

@Suppress("unused")
internal fun finiteOrNull(value: Double): Double? =
    if (value.isFinite() && abs(value) < Double.MAX_VALUE) value else null
