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

import dev.chargescope.app.data.UsbDataInfo
import dev.chargescope.app.data.UsbDataProbe
import dev.chargescope.app.data.UsbDataRole
import dev.chargescope.app.data.UsbFunction
import dev.chargescope.app.data.UsbLinkSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbFormatTest {
    @Test
    fun `UDC speed tokens map to USB generations and bit rates`() {
        val gen2x2 = UsbDataProbe.parseLinkSpeed("super-speed-plus-gen2x2")!!
        assertEquals("USB 3.2 Gen 2×2", gen2x2.version)
        assertEquals("20 Gbps", gen2x2.rate)
        assertEquals("super-speed-plus-gen2x2", gen2x2.raw)

        val gen2 = UsbDataProbe.parseLinkSpeed("super-speed-plus")!!
        assertEquals("USB 3.2 Gen 2", gen2.version)
        assertEquals("10 Gbps", gen2.rate)
        assertEquals("SuperSpeed+", gen2.speedClass)

        val gen2x1 = UsbDataProbe.parseLinkSpeed("super-speed-plus-gen2x1")!!
        assertEquals("USB 3.2 Gen 2", gen2x1.version)
        assertEquals("10 Gbps", gen2x1.rate)

        val gen1 = UsbDataProbe.parseLinkSpeed("super-speed")!!
        assertEquals("USB 3.2 Gen 1", gen1.version)
        assertEquals("5 Gbps", gen1.rate)
        assertEquals("SuperSpeed", gen1.speedClass)

        val hs = UsbDataProbe.parseLinkSpeed("high-speed")!!
        assertEquals("USB 2.0", hs.version)
        assertEquals("480 Mbps", hs.rate)
        assertEquals("High Speed", hs.speedClass)

        assertEquals("USB 1.1", UsbDataProbe.parseLinkSpeed("full-speed")!!.version)
        assertEquals("12 Mbps", UsbDataProbe.parseLinkSpeed("full-speed")!!.rate)
        assertEquals("USB 1.1", UsbDataProbe.parseLinkSpeed("low-speed")!!.version)
        assertEquals("1.5 Mbps", UsbDataProbe.parseLinkSpeed("low-speed")!!.rate)

        val custom = UsbDataProbe.parseLinkSpeed("mystery-link")!!
        assertEquals("USB", custom.version)
        assertEquals("mystery-link", custom.raw)

        assertNull(UsbDataProbe.parseLinkSpeed("UNKNOWN"))
        assertNull(UsbDataProbe.parseLinkSpeed(""))
        assertNull(UsbDataProbe.parseLinkSpeed("not attached"))
    }

    @Test
    fun `hidden UsbManager bandwidth values map to link speed labels`() {
        val low = UsbDataProbe.parseUsbManagerBandwidth("2")!!
        assertEquals("USB 1.1", low.version)
        assertEquals("1.5 Mbps", low.rate)

        val full = UsbDataProbe.parseUsbManagerBandwidth("12")!!
        assertEquals("USB 1.1", full.version)
        assertEquals("12 Mbps", full.rate)

        val high = UsbDataProbe.parseUsbManagerBandwidth("480")!!
        assertEquals("USB 2.0", high.version)
        assertEquals("480 Mbps", high.rate)
        assertEquals("High Speed", high.speedClass)

        val gen1 = UsbDataProbe.parseUsbManagerBandwidth("5120")!!
        assertEquals("USB 3.2 Gen 1", gen1.version)
        assertEquals("5 Gbps", gen1.rate)

        val gen2 = UsbDataProbe.parseUsbManagerBandwidth("10240")!!
        assertEquals("USB 3.2 Gen 2", gen2.version)
        assertEquals("10 Gbps", gen2.rate)

        assertEquals("USB 3.2 Gen 2×2", UsbDataProbe.parseUsbManagerBandwidth("20480")!!.version)
        assertEquals("20 Gbps", UsbDataProbe.parseUsbManagerBandwidth("20480")!!.rate)
        assertEquals("USB4", UsbDataProbe.parseUsbManagerBandwidth("40960")!!.version)
        assertEquals("40 Gbps", UsbDataProbe.parseUsbManagerBandwidth("40960")!!.rate)

        // Plain-Mbps variants are accepted as well.
        assertEquals("USB 3.2 Gen 1", UsbDataProbe.parseUsbManagerBandwidth("5000")!!.version)
        assertEquals("USB 3.2 Gen 2", UsbDataProbe.parseUsbManagerBandwidth("10000")!!.version)

        assertNull(UsbDataProbe.parseUsbManagerBandwidth("-1"))
        assertNull(UsbDataProbe.parseUsbManagerBandwidth("0"))
        assertNull(UsbDataProbe.parseUsbManagerBandwidth("12345"))
        assertNull(UsbDataProbe.parseUsbManagerBandwidth("nonsense"))
    }

    @Test
    fun `MTP plus ADB on a PC shows mode, function descriptions and link speed`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            functions = setOf(UsbFunction.ADB, UsbFunction.MTP),
            dataUnlocked = true,
            linkSpeed = UsbLinkSpeed("USB 2.0", "480 Mbps", "High Speed", "high-speed"),
            role = UsbDataRole.DEVICE,
        )
        val p = info.present()

        assertTrue(info.hasDataLink)
        assertEquals("DATA LINK", p.chip)
        assertTrue(p.chipActive)
        assertEquals("MTP + ADB", p.headline)
        assertEquals("File transfer + ADB debugging · connected to a USB host", p.detail)
        assertEquals("USB 2.0", p.speedValue)
        assertEquals("480 Mbps · High Speed", p.speedCaption)
        assertEquals("Device", p.roleValue)
        assertEquals("Phone is the USB peripheral", p.roleCaption)
    }

    @Test
    fun `ADB only matches a phone with USB debugging but no file transfer`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            functions = setOf(UsbFunction.ADB),
            dataUnlocked = false,
            role = UsbDataRole.DEVICE,
        )
        val p = info.present()

        assertTrue(info.hasDataLink)
        assertEquals("ADB", p.headline)
        assertEquals("ADB debugging · connected to a USB host", p.detail)
        assertEquals("Not exposed", p.speedValue)
        assertEquals("Kernel UDC speed unavailable", p.speedCaption)
        assertEquals("Device", p.roleValue)
    }

    @Test
    fun `locked file transfer is called out`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            functions = setOf(UsbFunction.MTP),
            dataUnlocked = false,
            role = UsbDataRole.DEVICE,
        )
        val p = info.present()
        assertEquals("MTP", p.headline)
        assertEquals("File transfer · connected to a USB host · file access locked until unlock", p.detail)
    }

    @Test
    fun `tethering function is shown first and debugging second`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            functions = setOf(UsbFunction.ADB, UsbFunction.RNDIS),
            role = UsbDataRole.DEVICE,
        )
        val p = info.present()
        assertEquals("RNDIS + ADB", p.headline)
        assertEquals("USB tethering + ADB debugging · connected to a USB host", p.detail)
    }

    @Test
    fun `configured port with no functions is charging only`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = false,
            functions = emptySet(),
            role = UsbDataRole.UNKNOWN,
        )
        val p = info.present()

        assertFalse(info.hasDataLink)
        assertEquals("NO DATA", p.chip)
        assertFalse(p.chipActive)
        assertEquals("Charging only", p.headline)
        assertEquals("No data functions active", p.detail)
        assertEquals(DASH, p.speedValue)
        assertEquals("No active data link", p.speedCaption)
        assertEquals(DASH, p.roleValue)
    }

    @Test
    fun `disconnected port shows not connected`() {
        val info = UsbDataInfo(usbStateAvailable = true)
        val p = info.present()

        assertFalse(info.hasDataLink)
        assertEquals("NOT CONNECTED", p.chip)
        assertEquals("Not connected", p.headline)
        assertEquals("No USB data connection", p.detail)
        assertEquals(DASH, p.speedValue)
        assertEquals(DASH, p.roleValue)
    }

    @Test
    fun `unavailable USB state falls back to not reported`() {
        val info = UsbDataInfo(usbStateAvailable = false)
        val p = info.present()

        assertFalse(info.hasDataLink)
        assertEquals("NOT REPORTED", p.chip)
        assertEquals("Not reported", p.headline)
        assertEquals("USB data state is not exposed by this device", p.detail)
        assertEquals("Not reported", p.roleCaption)
    }

    @Test
    fun `host mode with attached devices`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            hostMode = true,
            hostDeviceCount = 2,
            role = UsbDataRole.HOST,
        )
        val p = info.present()

        assertTrue(info.hasDataLink)
        assertEquals("DATA LINK", p.chip)
        assertEquals("Host mode", p.headline)
        assertEquals("2 USB devices attached as host", p.detail)
        assertEquals("Host", p.roleValue)
        assertEquals("Phone is the USB host", p.roleCaption)
    }

    @Test
    fun `host mode without downstream devices`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            hostMode = true,
            hostDeviceCount = 0,
            role = UsbDataRole.HOST,
        )
        val p = info.present()

        assertFalse(info.hasDataLink)
        assertEquals("NO DATA", p.chip)
        assertEquals("Host mode", p.headline)
        assertEquals("No downstream USB devices detected", p.detail)
    }

    @Test
    fun `single USB device host grammar`() {
        val info = UsbDataInfo(
            usbStateAvailable = true,
            connected = true,
            configured = true,
            hostMode = true,
            hostDeviceCount = 1,
            role = UsbDataRole.HOST,
        )
        assertEquals("1 USB device attached as host", info.present().detail)
    }
}
