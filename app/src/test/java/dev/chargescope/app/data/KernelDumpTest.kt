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

class KernelDumpTest {
    private val psBase = "/sys/class/power_supply"
    private val udcBase = "/sys/class/udc"
    private val typecBase = "/sys/class/typec"

    /**
     * Values captured from a Pixel 8a (Android 17) through `adb shell` while it was attached to a
     * PC's USB data port (SDP, 5 V / 3 A reported limit).
     */
    private fun pixelFiles(): MutableMap<String, String> = mutableMapOf(
        "$psBase/battery/type" to "Battery",
        "$psBase/battery/voltage_now" to "4321000",
        "$psBase/battery/current_now" to "1400000",
        "$psBase/battery/temp" to "290",
        "$psBase/battery/capacity" to "78",
        "$psBase/battery/cycle_count" to "551",
        "$psBase/battery/charge_full" to "4232000",
        "$psBase/usb/type" to "USB",
        "$psBase/usb/usb_type" to "Unknown [SDP] CDP DCP",
        "$psBase/usb/online" to "1",
        "$psBase/usb/voltage_now" to "4600000",
        "$psBase/usb/current_now" to "1572125",
        "$psBase/usb/voltage_max" to "5000000",
        "$psBase/usb/current_max" to "3000000",
        "$psBase/usb/input_current_limit" to "500000",
        // Port capability node that must not be mistaken for the active sink contract.
        "$psBase/tcpm-source-psy-i2c-max77759tcpc/usb_type" to "C [PD] PD_PPS",
        "$psBase/tcpm-source-psy-i2c-max77759tcpc/online" to "1",
        "$udcBase/11210000.dwc3/current_speed" to "super-speed-plus",
        "$udcBase/11210000.dwc3/maximum_speed" to "super-speed-plus-gen2x2",
        "$typecBase/port0/data_role" to "[device] host",
        "$typecBase/port0-partner/data_role" to "host",
    )

    private fun pixelDirs(): Map<String, List<String>> = mapOf(
        psBase to listOf("battery", "usb", "tcpm-source-psy-i2c-max77759tcpc"),
        udcBase to listOf("11210000.dwc3"),
        typecBase to listOf("port0", "port0-partner"),
    )

    private fun dumpFrom(files: Map<String, String>, dirs: Map<String, List<String>>): KernelDump =
        KernelDumpCollector.collect(read = { files[it] }, list = { dirs[it] })

    @Test
    fun `codec round trips sections and special characters`() {
        val original = KernelDump(
            powerSupply = mapOf(
                "usb" to mapOf(
                    "usb_type" to "[PD_PPS] SDP DCP CDP",
                    "online" to "2",
                ),
            ),
            udc = mapOf(
                "11210000.dwc3" to mapOf(
                    "current_speed" to "super-speed-plus",
                    "maximum_speed" to "super-speed-plus-gen2x2",
                ),
            ),
            typec = mapOf(
                "port0" to mapOf("data_role" to "[device] host"),
            ),
            usbManager = mapOf(
                UsbDataProbe.API_HINT_USB_BANDWIDTH to "480",
            ),
        )

        val encoded = KernelDumpCodec.encode(original)
        assertTrue(encoded.startsWith(KernelDumpCodec.HEADER + "\n"))
        assertTrue(encoded.trimEnd().endsWith(KernelDumpCodec.END))
        val decoded = KernelDumpCodec.decode(encoded)

        assertEquals(original, decoded)
        assertEquals(6, original.entryCount)
        assertFalse(original.isEmpty)
    }

    @Test
    fun `codec rejects a wrong header and ignores malformed lines`() {
        assertNull(KernelDumpCodec.decode(""))
        assertNull(KernelDumpCodec.decode("not a dump"))
        assertNull(KernelDumpCodec.decode("CSK0\nEND\n"))

        val withJunk = buildString {
            appendLine("CSK1")
            appendLine("PS !!! !!! !!!") // invalid base64
            appendLine("GARBAGE")
            appendLine("PS b25seS10d28=") // missing fields
            appendLine("END")
            appendLine("PS dXNl cG93ZXI=MQ") // must be ignored after END
        }
        val decoded = KernelDumpCodec.decode(withJunk)
        assertNotNull(decoded)
        assertTrue(decoded!!.isEmpty)
    }

    @Test
    fun `collector mirrors the real pixel fixture and filters typec partners`() {
        val dump = dumpFrom(pixelFiles(), pixelDirs())

        assertEquals(setOf("battery", "usb", "tcpm-source-psy-i2c-max77759tcpc"), dump.powerSupply.keys)
        assertEquals("Unknown [SDP] CDP DCP", dump.powerSupply["usb"]!!["usb_type"])
        assertEquals("4600000", dump.powerSupply["usb"]!!["voltage_now"])
        assertEquals("C [PD] PD_PPS", dump.powerSupply["tcpm-source-psy-i2c-max77759tcpc"]!!["usb_type"])
        // Attributes that were not requested or not present are not collected.
        assertFalse("charge_full" in dump.powerSupply["battery"]!!)

        assertEquals(setOf("11210000.dwc3"), dump.udc.keys)
        assertEquals("super-speed-plus", dump.udc["11210000.dwc3"]!!["current_speed"])
        assertEquals("super-speed-plus-gen2x2", dump.udc["11210000.dwc3"]!!["maximum_speed"])

        // port0-partner matches "port*" but is not a numbered Type-C port.
        assertEquals(setOf("port0"), dump.typec.keys)
        assertEquals("[device] host", dump.typec["port0"]!!["data_role"])
    }

    @Test
    fun `collector still probes fallback power supplies when listing is denied`() {
        val dump = dumpFrom(
            files = mapOf(
                "$psBase/battery/type" to "Battery",
                "$psBase/battery/voltage_now" to "4300000",
                "$psBase/usb/usb_type" to "PD_PPS",
                "$psBase/usb/online" to "2",
            ),
            dirs = emptyMap(),
        )
        assertEquals(setOf("battery", "usb"), dump.powerSupply.keys)
        assertEquals("PD_PPS", dump.powerSupply["usb"]!!["usb_type"])
        assertTrue(dump.udc.isEmpty())
    }

    @Test
    fun `dump reader exposes power supply udc and typec paths`() {
        val decoded = KernelDumpCodec.decode(KernelDumpCodec.encode(dumpFrom(pixelFiles(), pixelDirs())))!!
        val reader = DumpSysfsReader(decoded)

        assertEquals(
            setOf("battery", "usb", "tcpm-source-psy-i2c-max77759tcpc"),
            reader.list(psBase)!!.toSet(),
        )
        assertEquals(listOf("11210000.dwc3"), reader.list(udcBase))
        assertEquals(listOf("port0"), reader.list(typecBase))
        assertNull(reader.list("/sys/class/other"))

        assertEquals("1", reader.read("$psBase/usb/online"))
        assertEquals("super-speed-plus", reader.read("$udcBase/11210000.dwc3/current_speed"))
        assertEquals("[device] host", reader.read("$typecBase/port0/data_role"))
        assertNull(reader.read("$psBase/usb/not_an_attr"))
        assertNull(reader.read("$psBase/usb/type/extra"))
        assertNull(reader.read("$psBase/usb"))
        assertNull(reader.read("/sys/class/other/foo/bar"))
    }

    @Test
    fun `pixel PC data port yields direct SDP protocol and real USB measurements`() {
        val reader = DumpSysfsReader(dumpFrom(pixelFiles(), pixelDirs()))
        val probe = KernelChargerProbe(reader).probe()

        assertEquals(4.321, probe.batteryVoltageV!!, 1e-9)
        assertEquals(1.4, probe.batteryCurrentA!!, 1e-9)
        assertEquals(29.0, probe.batteryTempC!!, 1e-9)
        assertEquals(78, probe.batteryLevelPercent)
        assertEquals(551, probe.cycleCount)

        assertEquals(1, probe.usbOnline)
        assertEquals(4.6, probe.inputVoltageV!!, 1e-9)
        assertEquals(1.572125, probe.inputCurrentA!!, 1e-9)
        assertEquals(5.0, probe.maxVoltageV!!, 1e-9)
        assertEquals(3.0, probe.maxCurrentA!!, 1e-9)
        assertEquals(0.5, probe.inputCurrentLimitA!!, 1e-9)
        assertEquals("usb_type", probe.protocolCandidates.first().attribute)
        assertEquals("Unknown [SDP] CDP DCP", probe.protocolCandidates.first().raw)
        // The source-capability node must not be used as a candidate.
        assertFalse(probe.protocolCandidates.any { it.raw.contains("PD_PPS") })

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
        assertEquals(NegotiatedProtocol.SDP, protocol.negotiated)
        assertEquals("USB SDP", protocol.negotiatedLabel)
        assertEquals(ProtocolState.INACTIVE, protocol.pps)
        assertEquals(ProtocolState.INACTIVE, protocol.pd)
        assertEquals(ProtocolState.INACTIVE, protocol.qc)
        assertNull(protocol.estimate)
        assertTrue(protocol.summary!!.contains("usb/usb_type"))
    }

    @Test
    fun `pps charger fixture yields direct PPS state and measured vbus`() {
        val files = pixelFiles().apply {
            put("$psBase/usb/usb_type", "[PD_PPS] SDP DCP CDP")
            put("$psBase/usb/online", "2")
            put("$psBase/usb/voltage_now", "8900000")
            put("$psBase/usb/current_now", "2940000")
            put("$psBase/usb/current_max", "5000000")
        }
        val reader = DumpSysfsReader(dumpFrom(files, pixelDirs()))
        val probe = KernelChargerProbe(reader).probe()

        assertEquals(2, probe.usbOnline)
        assertEquals(8.9, probe.inputVoltageV!!, 1e-9)
        assertEquals(2.94, probe.inputCurrentA!!, 1e-9)
        assertEquals(5.0, probe.maxCurrentA!!, 1e-9)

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
        assertEquals("USB PD PPS", protocol.negotiatedLabel)
        assertEquals(ProtocolState.ACTIVE, protocol.pps)
        assertEquals(ProtocolState.ACTIVE, protocol.pd)
        assertEquals(ProtocolState.INACTIVE, protocol.qc)
        assertEquals("PD_PPS", protocol.rawType)
        assertNull(protocol.estimate)
        assertTrue(protocol.evidence.any { it == "usb/online = 2" })
    }

    @Test
    fun `privileged dump also feeds USB link speed and Type-C role probes`() {
        val reader = DumpSysfsReader(dumpFrom(pixelFiles(), pixelDirs()))

        // Simulates a root/Sui Shizuku helper or an OEM that lets the shell read UDC and Type-C.
        val kernel = UsbDataProbe.probeKernelReader(reader)
        val speed = kernel.linkSpeed
        assertNotNull(speed)
        assertEquals("USB 3.2 Gen 2", speed!!.version)
        assertEquals("10 Gbps", speed.rate)
        assertEquals("super-speed-plus", speed.raw)
        assertEquals(UsbDataRole.DEVICE, kernel.dataRole)
        assertTrue(kernel.evidence.contains("udc/11210000.dwc3/current_speed = super-speed-plus"))
        assertTrue(kernel.evidence.contains("typec/port0/data_role = [device] host"))
    }

    @Test
    fun `UDC probe returns no speed when privileged dump has no UDC section`() {
        val files = pixelFiles().apply {
            remove("$udcBase/11210000.dwc3/current_speed")
            remove("$udcBase/11210000.dwc3/maximum_speed")
        }
        val reader = DumpSysfsReader(dumpFrom(files, pixelDirs()))
        val kernel = UsbDataProbe.probeKernelReader(reader)

        assertNull(kernel.linkSpeed)
        assertEquals(UsbDataRole.DEVICE, kernel.dataRole)
        assertTrue(kernel.evidence.none { it.startsWith("udc/") })
    }

    @Test
    fun `hidden UsbManager bandwidth hint is used when no UDC speed node is readable`() {
        val files = pixelFiles().apply {
            remove("$udcBase/11210000.dwc3/current_speed")
            remove("$udcBase/11210000.dwc3/maximum_speed")
        }
        val dump = dumpFrom(files, pixelDirs()).copy(
            usbManager = mapOf(UsbDataProbe.API_HINT_USB_BANDWIDTH to "480"),
        )
        val reader = DumpSysfsReader(KernelDumpCodec.decode(KernelDumpCodec.encode(dump))!!)
        val kernel = UsbDataProbe.probeKernelReader(reader)

        val speed = kernel.linkSpeed
        assertNotNull(speed)
        assertEquals("USB 2.0", speed!!.version)
        assertEquals("480 Mbps", speed.rate)
        assertEquals("High Speed", speed.speedClass)
        assertEquals("UsbManager=480", speed.raw)
        assertTrue(kernel.evidence.contains("UsbManager.getUsbBandwidthMbps = 480"))
        assertEquals(UsbDataRole.DEVICE, kernel.dataRole)
    }

    @Test
    fun `UDC sysfs speed wins over the hidden UsbManager hint when both exist`() {
        val dump = dumpFrom(pixelFiles(), pixelDirs()).copy(
            usbManager = mapOf(UsbDataProbe.API_HINT_USB_BANDWIDTH to "480"),
        )
        val reader = DumpSysfsReader(dump)
        val kernel = UsbDataProbe.probeKernelReader(reader)

        assertEquals("USB 3.2 Gen 2", kernel.linkSpeed!!.version)
        assertEquals("10 Gbps", kernel.linkSpeed!!.rate)
        assertTrue(kernel.evidence.none { it.startsWith("UsbManager.") })
    }

    @Test
    fun `unknown hidden UsbManager value is ignored`() {
        val dump = KernelDump(usbManager = mapOf(UsbDataProbe.API_HINT_USB_BANDWIDTH to "-1"))
        val kernel = UsbDataProbe.probeKernelReader(DumpSysfsReader(dump))

        assertNull(kernel.linkSpeed)
        assertTrue(kernel.evidence.none { it.startsWith("UsbManager.") })
    }
}
