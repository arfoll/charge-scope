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

class SysfsTest {
    private class FakeReader(
        private val files: Map<String, String>,
        private val dirs: Map<String, List<String>> = emptyMap(),
    ) : SysfsReader {
        override fun read(path: String): String? = files[path]
        override fun list(path: String): List<String>? = dirs[path]
    }

    private val base = "/sys/class/power_supply"

    @Test
    fun `voltage parser accepts microvolts millivolts and volts`() {
        assertEquals(4.35, SysfsParse.voltageV("4350000")!!, 1e-9)
        assertEquals(4.35, SysfsParse.voltageV("4350")!!, 1e-9)
        assertEquals(4.35, SysfsParse.voltageV("4.35")!!, 1e-9)
        assertEquals(9.0, SysfsParse.voltageV("9000")!!, 1e-9)
        assertNull(SysfsParse.voltageV("0"))
        assertNull(SysfsParse.voltageV("-5000"))
        assertNull(SysfsParse.voltageV("not-a-number"))
        assertNull(SysfsParse.voltageV(null))
    }

    @Test
    fun `current parser accepts microamps and milliamps and keeps sign`() {
        assertEquals(1.5, SysfsParse.currentA("1500000")!!, 1e-9)
        assertEquals(1.5, SysfsParse.currentA("1500")!!, 1e-9)
        assertEquals(-0.5, SysfsParse.currentA("-500000")!!, 1e-9)
        assertEquals(-0.5, SysfsParse.currentA("-500")!!, 1e-9)
        assertEquals(0.0, SysfsParse.currentA("0")!!, 0.0)
        assertNull(SysfsParse.currentA("99000000"))
        assertNull(SysfsParse.currentA("oops"))
    }

    @Test
    fun `power and temperature parsers handle vendor unit variants`() {
        assertEquals(25.0, SysfsParse.powerW("25000000")!!, 1e-9)
        assertEquals(25.0, SysfsParse.powerW("25000")!!, 1e-9)
        assertNull(SysfsParse.powerW("999999999999"))

        assertEquals(34.2, SysfsParse.temperatureC("342")!!, 1e-9)
        assertEquals(34.2, SysfsParse.temperatureC("34200")!!, 1e-9)
        assertEquals(-5.0, SysfsParse.temperatureC("-50")!!, 1e-9)
        assertNull(SysfsParse.temperatureC("999999"))
    }

    @Test
    fun `bool and int parsers`() {
        assertEquals(true, SysfsParse.bool("1"))
        assertEquals(true, SysfsParse.bool("enabled"))
        assertEquals(true, SysfsParse.bool("2"))
        assertEquals(false, SysfsParse.bool("0"))
        assertEquals(false, SysfsParse.bool("false"))
        assertNull(SysfsParse.bool("maybe"))
        assertEquals(42, SysfsParse.int("42"))
        assertEquals(42, SysfsParse.int("42.0"))
        assertNull(SysfsParse.int("abc"))
    }

    @Test
    fun `probe reads a PPS supply and battery fallbacks`() {
        val files = mapOf(
            "$base/battery/type" to "Battery",
            "$base/battery/voltage_now" to "4321000",
            "$base/battery/current_now" to "1500000",
            "$base/battery/temp" to "330",
            "$base/battery/capacity" to "62",
            "$base/battery/cycle_count" to "123",
            "$base/usb/type" to "USB",
            "$base/usb/usb_type" to "[PD_PPS] SDP DCP CDP",
            "$base/usb/real_type" to "USB",
            "$base/usb/online" to "2",
            "$base/usb/pd_active" to "1",
            "$base/usb/pps_active" to "1",
            "$base/usb/voltage_now" to "8900000",
            "$base/usb/current_now" to "2950000",
            "$base/usb/voltage_max" to "11000000",
            "$base/usb/current_max" to "5000000",
            "$base/usb/input_current_limit" to "3000000",
            "$base/usb/input_power_limit" to "33000000",
            "$base/other/type" to "Mains",
        )
        val reader = FakeReader(files, mapOf(base to listOf("battery", "usb", "other")))
        val probe = KernelChargerProbe(reader, base).probe()

        assertEquals(4.321, probe.batteryVoltageV!!, 1e-9)
        assertEquals(1.5, probe.batteryCurrentA!!, 1e-9)
        assertEquals(33.0, probe.batteryTempC!!, 1e-9)
        assertEquals(62, probe.batteryLevelPercent)
        assertEquals(123, probe.cycleCount)

        assertEquals(2, probe.usbOnline)
        assertEquals(true, probe.pdFlag)
        assertEquals(true, probe.ppsFlag)
        assertEquals(8.9, probe.inputVoltageV!!, 1e-9)
        assertEquals(2.95, probe.inputCurrentA!!, 1e-9)
        assertEquals(3.0, probe.inputCurrentLimitA!!, 1e-9)
        assertEquals(33.0, probe.inputPowerLimitW!!, 1e-9)
        assertEquals(11.0, probe.maxVoltageV!!, 1e-9)
        assertEquals(5.0, probe.maxCurrentA!!, 1e-9)

        assertEquals("usb_type", probe.protocolCandidates.first().attribute)
        assertEquals("[PD_PPS] SDP DCP CDP", probe.protocolCandidates.first().raw)
        assertTrue(probe.extraEvidence.any { it == "usb/online = 2" })
        assertTrue(probe.extraEvidence.any { it.contains("pps_active") })

        val protocol = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = probe.protocolCandidates,
                usbOnline = probe.usbOnline,
                ppsFlag = probe.ppsFlag,
                pdFlag = probe.pdFlag,
                extraEvidence = probe.extraEvidence,
            ),
        )
        assertEquals(NegotiatedProtocol.PPS, protocol.negotiated)
        assertEquals(ProtocolState.ACTIVE, protocol.pps)
        assertEquals(ProtocolState.INACTIVE, protocol.qc)
        assertEquals(ProtocolState.ACTIVE, protocol.pd)
    }

    @Test
    fun `offline usb supply does not report stale input values`() {
        val files = mapOf(
            "$base/battery/type" to "Battery",
            "$base/usb/type" to "USB",
            "$base/usb/online" to "0",
            "$base/usb/voltage_now" to "5000000",
            "$base/usb/current_now" to "1000000",
            "$base/usb/current_max" to "3000000",
        )
        val reader = FakeReader(files, mapOf(base to listOf("battery", "usb")))
        val probe = KernelChargerProbe(reader, base).probe()

        assertEquals(0, probe.usbOnline)
        assertNull(probe.inputVoltageV)
        assertNull(probe.inputCurrentA)
        assertEquals(3.0, probe.maxCurrentA!!, 1e-9)
    }

    @Test
    fun `vendor millivolt and milliamp nodes are converted`() {
        val files = mapOf(
            "$base/battery/type" to "Battery",
            "$base/battery/voltage_now" to "4200",
            "$base/battery/current_now" to "-450",
            "$base/battery/temp" to "315",
            "$base/usb/type" to "USB",
            "$base/usb/online" to "1",
            "$base/usb/voltage_now" to "5000",
            "$base/usb/current_now" to "1500",
            "$base/usb/usb_type" to "SDP",
        )
        val reader = FakeReader(files, mapOf(base to listOf("battery", "usb")))
        val probe = KernelChargerProbe(reader, base).probe()

        assertEquals(4.2, probe.batteryVoltageV!!, 1e-9)
        assertEquals(-0.45, probe.batteryCurrentA!!, 1e-9)
        assertEquals(31.5, probe.batteryTempC!!, 1e-9)
        assertEquals(5.0, probe.inputVoltageV!!, 1e-9)
        assertEquals(1.5, probe.inputCurrentA!!, 1e-9)

        val protocol = ProtocolDetector.detect(
            ProtocolSignals(wiredChargingPossible = true, candidates = probe.protocolCandidates),
        )
        assertEquals(NegotiatedProtocol.SDP, protocol.negotiated)
        assertEquals(ProtocolState.INACTIVE, protocol.pd)
    }

    @Test
    fun `probe degrades to empty when SELinux denies everything`() {
        val probe = KernelChargerProbe(FakeReader(emptyMap()), base).probe()
        assertEquals(KernelProbe(), probe)
    }

    @Test
    fun `probe still checks fallback usb path when directory listing is denied`() {
        val files = mapOf(
            "$base/usb/usb_type" to "PD_PPS",
            "$base/usb/online" to "2",
        )
        // No directory listing available, as on a locked-down retail device.
        val probe = KernelChargerProbe(FakeReader(files), base).probe()
        assertEquals(2, probe.usbOnline)
        assertEquals(1, probe.protocolCandidates.size)
        assertEquals("PD_PPS", probe.protocolCandidates.first().raw)
        assertFalse(probe.protocolCandidates.any { it.origin.startsWith("battery/") })
    }

    @Test
    fun `battery supply is preferred over maxfg style fallback names`() {
        val files = mapOf(
            "$base/maxfg/type" to "Battery",
            "$base/battery/type" to "Battery",
            "$base/battery/voltage_now" to "4300000",
            "$base/maxfg/voltage_now" to "4100000",
        )
        val reader = FakeReader(files, mapOf(base to listOf("maxfg", "battery")))
        val probe = KernelChargerProbe(reader, base).probe()
        assertEquals(4.3, probe.batteryVoltageV!!, 1e-9)
        assertNotNull(probe)
    }
}
