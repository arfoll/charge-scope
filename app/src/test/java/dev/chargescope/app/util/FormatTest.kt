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
import dev.chargescope.app.data.PlugType
import dev.chargescope.app.data.PowerConnection
import dev.chargescope.app.data.ProtocolInfo
import dev.chargescope.app.data.ProtocolState
import dev.chargescope.app.data.Sample
import dev.chargescope.app.data.isEffectivelyCharging
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    private fun snapshot(
        status: ChargeStatus = ChargeStatus.CHARGING,
        power: PowerConnection = PowerConnection(setOf(PlugType.USB)),
        batteryLevelPercent: Int? = 68,
        batteryVoltageV: Double? = 4.22,
        batteryCurrentA: Double? = 1.43,
        batteryPowerW: Double? = 6.03,
        averageCurrentA: Double? = 1.1,
        inputPowerW: Double? = 9.0,
        inputCurrentA: Double? = 2.0,
    ) = ChargeSnapshot(
        timestamp = 1_000L,
        status = status,
        power = power,
        batteryLevelPercent = batteryLevelPercent,
        batteryVoltageV = batteryVoltageV,
        batteryCurrentA = batteryCurrentA,
        batteryPowerW = batteryPowerW,
        batteryTempC = 29.3,
        health = "Good",
        technology = "Li-ion",
        chargeCounterMah = 2_754.0,
        remainingEnergyWh = 11.37,
        averageCurrentA = averageCurrentA,
        timeToFullMinutes = 72,
        cycleCount = 551,
        chargerMaxVoltageV = 5.0,
        chargerMaxCurrentA = 3.0,
        inputVoltageV = null,
        inputCurrentA = inputCurrentA,
        inputPowerW = inputPowerW,
        inputCurrentLimitA = null,
        inputPowerLimitW = null,
        protocol = ProtocolInfo(),
    )

    @Test
    fun `number formatting uses a real minus sign and never shows negative zero`() {
        assertEquals("5.68", formatNumber(5.678, 2))
        assertEquals("−5.68", formatNumber(-5.678, 2))
        assertEquals("0.0", formatNumber(-0.04, 1))
        assertEquals("0.0", formatNumber(0.0, 1))
        assertEquals("0.0", formatNumber(-0.0, 1))
        assertEquals("0.00", formatNumber(-0.001, 2))
        assertEquals(DASH, formatNumber(Double.NaN, 1))
        assertEquals(DASH, formatNumber(Double.POSITIVE_INFINITY, 1))
    }

    @Test
    fun `metric formatters handle nulls and units`() {
        assertEquals("4.20", formatVoltage(4.2))
        assertEquals(DASH, formatVoltage(null))
        assertEquals("−0.50", formatCurrent(-0.5))
        assertEquals("5.7", formatPower(5.67))
        assertEquals("0.04", formatPower(0.04))
        assertEquals("0.0", formatPower(0.0))
        assertEquals("−0.04", formatPower(-0.04))
        assertEquals(DASH, formatPower(null))
        assertEquals("34.3", formatTemperature(34.26))
        assertEquals("68", formatPercent(68))
        assertEquals(DASH, formatPercent(null))
        assertEquals("2,754", formatMah(2_754.2))
        assertEquals("850.4", formatMah(850.4))
        assertEquals(DASH, formatMah(null))
        assertEquals("11.4", formatEnergyWh(11.37))
        assertEquals("5.68", formatEnergyWh(5.678))
        assertEquals("1,234", formatInteger(1234))
        assertEquals(DASH, formatInteger(null))
    }

    @Test
    fun `minutes formatting covers minutes hours days and unknown`() {
        assertEquals("<1 min", formatMinutes(0))
        assertEquals("45 min", formatMinutes(45))
        assertEquals("1 h 0 m", formatMinutes(60))
        assertEquals("1 h 12 m", formatMinutes(72))
        assertEquals("1 d 1 h", formatMinutes(1500))
        assertEquals(DASH, formatMinutes(null))
        assertEquals(DASH, formatMinutes(-1))
    }

    @Test
    fun `plugged extra bitmask decodes every source and combinations`() {
        assertEquals(PowerConnection.NONE, PowerConnection.fromPluggedExtra(0))
        assertEquals("None", PowerConnection.fromPluggedExtra(0).label)
        assertEquals(setOf(PlugType.USB), PowerConnection.fromPluggedExtra(2).types)
        assertEquals(setOf(PlugType.AC), PowerConnection.fromPluggedExtra(1).types)
        assertEquals(setOf(PlugType.WIRELESS), PowerConnection.fromPluggedExtra(4).types)
        assertEquals(setOf(PlugType.DOCK), PowerConnection.fromPluggedExtra(8).types)
        assertEquals(setOf(PlugType.UNKNOWN), PowerConnection.fromPluggedExtra(16).types)
        assertEquals("Other", PowerConnection.fromPluggedExtra(16).label)

        val combo = PowerConnection.fromPluggedExtra(3)
        assertEquals(setOf(PlugType.AC, PlugType.USB), combo.types)
        assertEquals("USB + AC", combo.label)
        assertTrue(combo.isPluggedIn)
        assertTrue(combo.hasWired)
        assertFalse(combo.isWirelessOrDock)
        assertEquals("USB + AC", combo.shortLabelUpper())

        assertFalse(PowerConnection.fromPluggedExtra(0).isPluggedIn)
        assertFalse(PowerConnection.fromPluggedExtra(0).hasWired)
        assertFalse(PowerConnection.fromPluggedExtra(0).isWirelessOrDock)
        assertEquals("NO CABLE", PowerConnection.fromPluggedExtra(0).shortLabelUpper())

        val wireless = PowerConnection.fromPluggedExtra(4)
        assertTrue(wireless.isWirelessOrDock)
        assertFalse(wireless.hasWired)

        val wirelessAndDock = PowerConnection.fromPluggedExtra(12)
        assertTrue(wirelessAndDock.isWirelessOrDock)
        assertEquals("Wireless + Dock", wirelessAndDock.label)
    }

    @Test
    fun `headline states reflect plug and battery status`() {
        assertEquals(HeadlineState.CHARGING, snapshot().headlineState())
        assertEquals(HeadlineState.FULL, snapshot(status = ChargeStatus.FULL).headlineState())
        assertEquals(
            HeadlineState.NOT_CHARGING,
            snapshot(status = ChargeStatus.NOT_CHARGING).headlineState(),
        )
        assertEquals(
            HeadlineState.DISCHARGING,
            snapshot(status = ChargeStatus.DISCHARGING).headlineState(),
        )
        assertEquals(
            HeadlineState.CHARGER_CONNECTED,
            snapshot(status = ChargeStatus.UNKNOWN).headlineState(),
        )
        assertEquals(
            HeadlineState.ON_BATTERY,
            snapshot(status = ChargeStatus.DISCHARGING, power = PowerConnection.NONE).headlineState(),
        )
        assertEquals(
            HeadlineState.ON_BATTERY,
            snapshot(status = ChargeStatus.FULL, power = PowerConnection.NONE).headlineState(),
        )
        assertEquals(
            HeadlineState.CHARGING,
            snapshot(
                power = PowerConnection(setOf(PlugType.WIRELESS)),
                status = ChargeStatus.CHARGING,
            ).headlineState(),
        )
    }

    @Test
    fun `power subtitle describes direction and cell values`() {
        assertEquals(
            "into the battery · 4.22 V × 1.43 A",
            snapshot().powerSubtitle(),
        )
        assertEquals(
            "drawn from the battery · 4.22 V × −0.50 A",
            snapshot(
                status = ChargeStatus.DISCHARGING,
                power = PowerConnection.NONE,
                batteryPowerW = -2.11,
                batteryCurrentA = -0.5,
            ).powerSubtitle(),
        )
        assertEquals(
            "drawn from the battery · 4.22 V × −0.50 A",
            snapshot(batteryPowerW = -2.11, batteryCurrentA = -0.5).powerSubtitle(),
        )
        assertEquals(
            "waiting for voltage and current",
            snapshot(batteryVoltageV = null, batteryCurrentA = null, batteryPowerW = null).powerSubtitle(),
        )
    }

    @Test
    fun `snapshot polarity inversion flips only battery-side values`() {
        val original = snapshot(batteryPowerW = 6.03, batteryCurrentA = 1.43, averageCurrentA = 1.1)
        val inverted = original.withInvertedPolarity(true)

        assertEquals(-6.03, inverted.batteryPowerW!!, 1e-9)
        assertEquals(-1.43, inverted.batteryCurrentA!!, 1e-9)
        assertEquals(-1.1, inverted.averageCurrentA!!, 1e-9)
        assertEquals(2.0, inverted.inputCurrentA!!, 1e-9)
        assertEquals(9.0, inverted.inputPowerW!!, 1e-9)
        assertEquals(4.22, inverted.batteryVoltageV!!, 0.0)
        assertEquals(original, original.withInvertedPolarity(false))
        assertEquals(original, inverted.withInvertedPolarity(true))

        val zero = snapshot(batteryPowerW = 0.0, batteryCurrentA = 0.0, averageCurrentA = 0.0)
            .withInvertedPolarity(true)
        assertFalse(zero.batteryPowerW!!.toRawBits() == (-0.0).toRawBits())
        assertEquals(0.0, zero.batteryCurrentA!!, 0.0)
    }

    @Test
    fun `sample polarity inversion preserves gaps and other fields`() {
        val sample = Sample(
            timestamp = 123L,
            batteryPowerW = 6.5f,
            batteryVoltageV = 4.2f,
            batteryCurrentA = 1.5f,
            batteryTempC = 30f,
            inputVoltageV = Float.NaN,
            inputCurrentA = Float.NaN,
            inputPowerW = Float.NaN,
            batteryLevelPercent = 70f,
            charging = true,
        )
        val inverted = sample.withInvertedPolarity(true)
        assertEquals(-6.5f, inverted.batteryPowerW, 0f)
        assertEquals(-1.5f, inverted.batteryCurrentA, 0f)
        assertTrue(inverted.inputVoltageV.isNaN())
        assertTrue(inverted.inputPowerW.isNaN())
        assertEquals(4.2f, inverted.batteryVoltageV, 0f)
        assertEquals(123L, inverted.timestamp)
        assertTrue(inverted.charging)
        assertEquals(sample, sample.withInvertedPolarity(false))

        val gap = Sample(
            timestamp = 1L,
            batteryPowerW = Float.NaN,
            batteryVoltageV = Float.NaN,
            batteryCurrentA = Float.NaN,
            batteryTempC = Float.NaN,
            inputVoltageV = Float.NaN,
            inputCurrentA = Float.NaN,
            inputPowerW = Float.NaN,
            batteryLevelPercent = Float.NaN,
            charging = false,
        )
        assertTrue(gap.withInvertedPolarity(true).batteryPowerW.isNaN())
    }

    @Test
    fun `snapshot converts to a sample with NaN for missing values`() {
        val sample = snapshot(
            batteryPowerW = null,
            batteryVoltageV = 4.2,
            batteryCurrentA = null,
            inputCurrentA = null,
            inputPowerW = null,
        ).toSample()
        assertTrue(sample.batteryPowerW.isNaN())
        assertTrue(sample.batteryCurrentA.isNaN())
        assertTrue(sample.inputPowerW.isNaN())
        assertEquals(4.2f, sample.batteryVoltageV, 0f)
        assertEquals(68f, sample.batteryLevelPercent, 0f)
        assertTrue(sample.charging)

        val unplugged = snapshot(power = PowerConnection.NONE).toSample()
        assertFalse(unplugged.charging)
    }

    @Test
    fun `effectively charging requires plug and charging status`() {
        assertTrue(snapshot().isEffectivelyCharging)
        assertFalse(snapshot(status = ChargeStatus.FULL).isEffectivelyCharging)
        assertFalse(snapshot(power = PowerConnection.NONE).isEffectivelyCharging)
    }

    @Test
    fun `protocol labels`() {
        assertEquals("Active", protocolStateLabel(ProtocolState.ACTIVE))
        assertEquals("Not active", protocolStateLabel(ProtocolState.INACTIVE))
        assertEquals("Not reported", protocolStateLabel(ProtocolState.UNKNOWN))
    }
}
