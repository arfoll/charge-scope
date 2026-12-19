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

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build

/**
 * Reads one [ChargeSnapshot] from Android's public BatteryManager plus best-effort kernel nodes.
 *
 * Public API values are preferred. Kernel readings fill in charger-side information that Android
 * does not publish (VBUS, input current, protocol hints) and act as a fallback when a fuel-gauge
 * property is unsupported.
 */
class BatteryRepository(
    context: Context,
    private val privilegedSource: PrivilegedKernelSource? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext
    private val batteryManager =
        appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val usbDataProbe = UsbDataProbe(appContext)
    private val appReader = FileSysfsReader()

    fun read(): ChargeSnapshot {
        val now = clock()
        // Use the optional Shizuku kernel dump when active; otherwise read sysfs as this app.
        val privilegedReader = privilegedSource?.reader()
        val kernelReader: SysfsReader = privilegedReader ?: appReader
        val kernel = KernelChargerProbe(kernelReader).probe()
        val usbData = usbDataProbe.probe(kernelReader)
        val intent = readBatteryIntent()

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val power = PowerConnection.fromPluggedExtra(plugged)

        val status = mapStatus(
            intent?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
                ?: intProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
                ?: 0,
        )

        val level = readLevel(intent) ?: kernel.batteryLevelPercent
        val voltage = readVoltage(intent) ?: kernel.batteryVoltageV
        val current = intProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.let { it / 1_000_000.0 }
            ?: kernel.batteryCurrentA
        val batteryPower = if (voltage != null && current != null) voltage * current else null

        val temperature = readTemperature(intent) ?: kernel.batteryTempC
        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)?.let(::mapHealth)
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.trim()?.takeIf { it.isNotEmpty() }

        val chargeCounter = intProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            ?.takeIf { it > 0 }
            ?.let { it / 1_000.0 }
        val energyCounter = longProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
            ?.takeIf { it > 0 }
            ?.let { it / 1_000_000_000.0 }
        val averageCurrent = intProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            ?.let { it / 1_000_000.0 }

        val timeToFull = readChargeTimeRemainingMinutes()
        val cycleCount = readCycleCount(intent) ?: kernel.cycleCount

        // These two extras are hidden in the SDK but have been included in ACTION_BATTERY_CHANGED
        // by AOSP for years (`dumpsys battery` shows them). They are optional and treated as
        // untrusted hints: only positive, plausible values are used.
        val hiddenMaxCurrentA = intent?.getIntExtra(EXTRA_MAX_CHARGING_CURRENT, 0)
            ?.takeIf { it > 0 }
            ?.let { it / 1_000_000.0 }
            ?.takeIf { it in 0.0..30.0 }
        val hiddenMaxVoltageV = intent?.getIntExtra(EXTRA_MAX_CHARGING_VOLTAGE, 0)
            ?.takeIf { it > 0 }
            ?.let { it / 1_000_000.0 }
            ?.takeIf { it in 1.0..60.0 }

        val maxCurrent = hiddenMaxCurrentA ?: kernel.maxCurrentA
        val maxVoltage = hiddenMaxVoltageV ?: kernel.maxVoltageV

        val inputCurrent = kernel.inputCurrentA
        val inputPower = if (kernel.inputVoltageV != null && inputCurrent != null) {
            kernel.inputVoltageV * inputCurrent
        } else {
            null
        }

        val detectedProtocol = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = power.hasWired,
                candidates = kernel.protocolCandidates,
                usbOnline = kernel.usbOnline,
                ppsFlag = kernel.ppsFlag,
                pdFlag = kernel.pdFlag,
                extraEvidence = kernel.extraEvidence,
            ),
        )
        // Record when the kernel attributes came from the optional privileged helper so the
        // evidence sheet can distinguish a Shizuku shell/root read from an ordinary app read.
        val privilegedLabel = if (privilegedReader != null) {
            privilegedSource?.label() ?: "Shizuku"
        } else {
            null
        }
        val sourcedProtocol = if (privilegedLabel != null) {
            detectedProtocol.copy(
                evidence = listOf("privileged kernel source: $privilegedLabel") + detectedProtocol.evidence,
            )
        } else {
            detectedProtocol
        }
        // When the kernel gives no direct protocol answer, attach a clearly-labelled guess built
        // from charging power, charger limits and whether the port has an active data host.
        val protocol = if (sourcedProtocol.negotiated == NegotiatedProtocol.UNKNOWN && power.hasWired) {
            val dataHostAttached = usbData.hasDataLink && usbData.role != UsbDataRole.HOST
            sourcedProtocol.copy(
                estimate = ProtocolEstimator.estimate(
                    power = power,
                    status = status,
                    batteryPowerW = batteryPower,
                    inputVoltageV = kernel.inputVoltageV,
                    inputPowerW = inputPower,
                    chargerMaxVoltageV = maxVoltage,
                    chargerMaxCurrentA = maxCurrent,
                    hasDataHost = dataHostAttached,
                ),
            )
        } else {
            sourcedProtocol
        }

        return ChargeSnapshot(
            timestamp = now,
            status = status,
            power = power,
            batteryLevelPercent = level,
            batteryVoltageV = voltage,
            batteryCurrentA = current,
            batteryPowerW = batteryPower,
            batteryTempC = temperature,
            health = health,
            technology = technology,
            chargeCounterMah = chargeCounter,
            remainingEnergyWh = energyCounter,
            averageCurrentA = averageCurrent,
            timeToFullMinutes = timeToFull,
            cycleCount = cycleCount,
            chargerMaxVoltageV = maxVoltage,
            chargerMaxCurrentA = maxCurrent,
            inputVoltageV = kernel.inputVoltageV,
            inputCurrentA = inputCurrent,
            inputPowerW = inputPower,
            inputCurrentLimitA = kernel.inputCurrentLimitA,
            inputPowerLimitW = kernel.inputPowerLimitW,
            protocol = protocol,
            usbData = usbData,
        )
    }

    private fun readBatteryIntent(): Intent? = runCatching {
        appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()

    private fun readLevel(intent: Intent?): Int? {
        if (intent != null) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0 && level <= scale) {
                return Math.round(level * 100.0 / scale).toInt().coerceIn(0, 100)
            }
        }
        return intProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
    }

    private fun readVoltage(intent: Intent?): Double? {
        if (intent != null && intent.hasExtra(BatteryManager.EXTRA_VOLTAGE)) {
            val millivolts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            if (millivolts > 0) {
                val volts = millivolts / 1_000.0
                if (volts in 1.0..20.0) return volts
            }
        }
        return null
    }

    private fun readTemperature(intent: Intent?): Double? {
        if (intent != null && intent.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tenths in -500..1_500) return tenths / 10.0
        }
        return null
    }

    private fun readCycleCount(intent: Intent?): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && intent != null &&
            intent.hasExtra(BatteryManager.EXTRA_CYCLE_COUNT)
        ) {
            val cycles = intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
            if (cycles >= 0) return cycles
        }
        return null
    }

    private fun readChargeTimeRemainingMinutes(): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val millis = runCatching { batteryManager.computeChargeTimeRemaining() }.getOrNull() ?: return null
        if (millis <= 0L || millis > SEVEN_DAYS_MS) return null
        return ((millis + 30_000L) / 60_000L).coerceAtLeast(0L)
    }

    private fun intProperty(id: Int): Int? = runCatching {
        batteryManager.getIntProperty(id)
    }.getOrNull()?.takeIf { it != Int.MIN_VALUE }

    private fun longProperty(id: Int): Long? = runCatching {
        batteryManager.getLongProperty(id)
    }.getOrNull()?.takeIf { it != Long.MIN_VALUE }

    private fun mapStatus(status: Int): ChargeStatus = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> ChargeStatus.CHARGING
        BatteryManager.BATTERY_STATUS_DISCHARGING -> ChargeStatus.DISCHARGING
        BatteryManager.BATTERY_STATUS_FULL -> ChargeStatus.FULL
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> ChargeStatus.NOT_CHARGING
        else -> ChargeStatus.UNKNOWN
    }

    private fun mapHealth(health: Int): String? = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        else -> null // UNKNOWN or an OEM-specific value
    }

    private companion object {
        const val EXTRA_MAX_CHARGING_CURRENT = "max_charging_current"
        const val EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage"
        const val SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000
    }
}
