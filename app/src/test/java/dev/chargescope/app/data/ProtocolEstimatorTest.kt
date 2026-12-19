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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolEstimatorTest {
    private val usb = PowerConnection(setOf(PlugType.USB))
    private val ac = PowerConnection(setOf(PlugType.AC))

    private fun estimate(
        status: ChargeStatus = ChargeStatus.CHARGING,
        batteryPowerW: Double? = null,
        inputVoltageV: Double? = null,
        inputPowerW: Double? = null,
        maxV: Double? = null,
        maxI: Double? = null,
        hasDataHost: Boolean = false,
        power: PowerConnection = usb,
    ): ProtocolEstimate? = ProtocolEstimator.estimate(
        power = power,
        status = status,
        batteryPowerW = batteryPowerW,
        inputVoltageV = inputVoltageV,
        inputPowerW = inputPowerW,
        chargerMaxVoltageV = maxV,
        chargerMaxCurrentA = maxI,
        hasDataHost = hasDataHost,
    )

    @Test
    fun `pixel on a PC data port at about 6 W is estimated as basic 5 V`() {
        val result = estimate(
            batteryPowerW = 5.7,
            maxV = 5.0,
            maxI = 3.0,
            hasDataHost = true,
        )!!
        assertEquals("Standard 5 V", result.headline)
        assertEquals(EstimateLevel.UNLIKELY, result.pps)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
        assertEquals(EstimateLevel.UNLIKELY, result.pd)
        assertTrue(result.summary.contains("5.7 W"))
        assertTrue(result.summary.contains("USB data host"))
        assertTrue(result.summary.contains("5.0 V × 3.0 A"))
        assertFalse(result.summary.contains("with with"))
    }

    @Test
    fun `low power without data host or limit is also standard 5 V`() {
        val result = estimate(batteryPowerW = 6.0)!!
        assertEquals("Standard 5 V", result.headline)
        assertEquals(EstimateLevel.UNLIKELY, result.pd)
        assertFalse(result.summary.contains("USB data host"))
        assertFalse(result.summary.contains("with with"))
    }

    @Test
    fun `non wired connections get no estimate`() {
        assertNull(estimate(batteryPowerW = 20.0, power = PowerConnection.NONE))
        assertNull(estimate(batteryPowerW = 20.0, power = PowerConnection(setOf(PlugType.WIRELESS))))
        assertNull(estimate(batteryPowerW = 20.0, power = PowerConnection(setOf(PlugType.DOCK))))
        assertNotNull(estimate(batteryPowerW = 20.0, maxV = 9.0, maxI = 3.21, power = ac))
    }

    @Test
    fun `fixed 9 V rail without further context is likely USB PD`() {
        val result = estimate(batteryPowerW = 27.0, maxV = 9.0, maxI = 3.0)!!
        assertEquals("USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
        assertTrue(result.summary.contains("9.0 V"))
    }

    @Test
    fun `fixed high voltage on a PC data host is estimated as USB PD with PPS and QC unlikely`() {
        val result = estimate(batteryPowerW = 27.0, maxV = 9.0, maxI = 3.0, hasDataHost = true)!!
        assertEquals("USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.UNLIKELY, result.pps)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
        assertTrue(result.summary.contains("USB data host"))
    }

    @Test
    fun `observed non standard VBUS suggests PPS`() {
        val result = estimate(
            batteryPowerW = 22.0,
            inputVoltageV = 8.4,
            inputPowerW = 23.5,
        )!!
        assertEquals("PPS / USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pps)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
        assertTrue(result.summary.contains("observed VBUS"))
        assertTrue(result.summary.contains("8.4 V"))
    }

    @Test
    fun `non standard reported voltage limit suggests PPS`() {
        val result = estimate(batteryPowerW = 18.0, maxV = 8.4, maxI = 3.0)!!
        assertEquals("PPS / USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pps)
        assertTrue(result.summary.contains("reported limit"))
    }

    @Test
    fun `standard rail close to 9 V still counts as fixed`() {
        val result = estimate(batteryPowerW = 20.0, maxV = 9.3, maxI = 3.0)!!
        assertEquals("USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pd)
    }

    @Test
    fun `high voltage with more than 3_25 A limit suggests PPS or high current PD`() {
        val result = estimate(batteryPowerW = 40.0, maxV = 9.0, maxI = 5.0)!!
        assertEquals("PPS / USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pps)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
    }

    @Test
    fun `ten to eighteen watts at five volts is high current five volts`() {
        val result = estimate(batteryPowerW = 15.0, maxV = 5.0, maxI = 3.0)!!
        assertEquals("5 V high current", result.headline)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.pd)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
    }

    @Test
    fun `ten to eighteen watts with no limit is an unclear fast charge guess`() {
        val result = estimate(batteryPowerW = 12.0)!!
        assertEquals("Fast charging", result.headline)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
        assertEquals(EstimateLevel.POSSIBLE, result.pd)
    }

    @Test
    fun `eighteen watts or more at five volts points to PD or PPS`() {
        val result = estimate(batteryPowerW = 25.0, maxV = 5.0, maxI = 5.0)!!
        assertEquals("USB PD / PPS", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pps)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
    }

    @Test
    fun `eighteen watts or more without a voltage hint is likely USB PD`() {
        val result = estimate(batteryPowerW = 25.0)!!
        assertEquals("USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
    }

    @Test
    fun `input power is used when it is higher than net battery power`() {
        val result = estimate(
            batteryPowerW = 4.0,
            inputVoltageV = 5.1,
            inputPowerW = 25.0,
            maxV = 5.0,
            maxI = 5.0,
        )!!
        assertEquals("USB PD / PPS", result.headline)
        assertTrue(result.summary.contains("25.0 W"))
    }

    @Test
    fun `a fifteen watt five volt no power limit is standard five volts`() {
        val result = estimate(status = ChargeStatus.NOT_CHARGING, maxV = 5.0, maxI = 3.0)!!
        assertEquals("Standard 5 V", result.headline)
        assertEquals(EstimateLevel.UNLIKELY, result.pps)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
        assertEquals(EstimateLevel.UNLIKELY, result.pd)
    }

    @Test
    fun `higher than eighteen watt five volt limit without power points to PD or PPS`() {
        val result = estimate(status = ChargeStatus.NOT_CHARGING, maxV = 5.0, maxI = 5.0)!!
        assertEquals("USB PD / PPS", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pps)
        assertEquals(EstimateLevel.LIKELY, result.pd)
        assertEquals(EstimateLevel.UNLIKELY, result.qc)
    }

    @Test
    fun `full battery with five volt limit is unclear because taper hides the mode`() {
        val result = estimate(status = ChargeStatus.FULL, batteryPowerW = 0.2, maxV = 5.0, maxI = 3.0)!!
        assertEquals("Unclear", result.headline)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
        assertEquals(EstimateLevel.POSSIBLE, result.pd)
        assertTrue(result.summary.contains("full", ignoreCase = true))
    }

    @Test
    fun `full battery with high voltage limit still shows the high voltage guess`() {
        val result = estimate(status = ChargeStatus.FULL, batteryPowerW = 0.2, maxV = 9.0, maxI = 3.0)!!
        assertEquals("USB PD", result.headline)
        assertEquals(EstimateLevel.LIKELY, result.pd)
    }

    @Test
    fun `no data at all gives an unclear estimate`() {
        val result = estimate(status = ChargeStatus.CHARGING)!!
        assertEquals("Unclear", result.headline)
        assertEquals(EstimateLevel.POSSIBLE, result.pps)
        assertEquals(EstimateLevel.POSSIBLE, result.qc)
        assertEquals(EstimateLevel.POSSIBLE, result.pd)
        assertTrue(result.summary.contains("Not enough data"))
    }

    @Test
    fun `summaries stay short enough for the card`() {
        val results = listOf(
            estimate(batteryPowerW = 5.7, maxV = 5.0, maxI = 3.0, hasDataHost = true),
            estimate(batteryPowerW = 27.0, maxV = 9.0, maxI = 3.0),
            estimate(batteryPowerW = 22.0, inputVoltageV = 8.4, inputPowerW = 23.5),
            estimate(batteryPowerW = 15.0, maxV = 5.0, maxI = 3.0),
            estimate(batteryPowerW = 25.0, maxV = 5.0, maxI = 5.0),
            estimate(status = ChargeStatus.NOT_CHARGING, maxV = 5.0, maxI = 3.0),
        )
        for (result in results) {
            assertNotNull(result)
            assertTrue("summary too long: ${result!!.summary}", result.summary.length <= 210)
            assertTrue(result.summary.endsWith("."))
        }
    }
}
