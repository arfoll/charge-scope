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

class ProtocolDetectorTest {
    @Test
    fun `selected PD PPS token is read directly`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(
                    ProtocolCandidate("usb_type", "[PD_PPS] SDP DCP CDP", "usb/usb_type"),
                    ProtocolCandidate("type", "USB_PD", "usb/type"),
                ),
            ),
        )

        assertEquals(NegotiatedProtocol.PPS, info.negotiated)
        assertEquals(ProtocolState.ACTIVE, info.pps)
        assertEquals(ProtocolState.ACTIVE, info.pd)
        assertEquals(ProtocolState.INACTIVE, info.qc)
        assertEquals("USB PD PPS", info.negotiatedLabel)
        assertEquals("PD_PPS", info.rawType)
        assertEquals("usb/usb_type", info.rawSource)
        assertTrue(info.hasProtocolData)
        assertTrue(info.summary!!.contains("PD_PPS"))
        assertNull(info.estimate)
        assertTrue(info.evidence.any { it.contains("usb/usb_type") && it.contains("PD_PPS") })
    }

    @Test
    fun `static qcom USB_PD type does not override real SDP without pd flag`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(
                    ProtocolCandidate("usb_type", "Unknown [SDP] CDP DCP", "usb/usb_type"),
                    ProtocolCandidate("real_type", "USB", "usb/real_type"),
                    ProtocolCandidate("type", "USB_PD", "usb/type"),
                ),
            ),
        )

        assertEquals(NegotiatedProtocol.SDP, info.negotiated)
        assertEquals("USB SDP", info.negotiatedLabel)
        assertEquals(ProtocolState.INACTIVE, info.pps)
        assertEquals(ProtocolState.INACTIVE, info.pd)
        assertEquals(ProtocolState.INACTIVE, info.qc)
    }

    @Test
    fun `type USB_PD is only trusted when pd_active agrees`() {
        val candidates = listOf(ProtocolCandidate("type", "USB_PD", "usb/type"))

        val withoutFlag = ProtocolDetector.detect(
            ProtocolSignals(wiredChargingPossible = true, candidates = candidates),
        )
        assertEquals(NegotiatedProtocol.UNKNOWN, withoutFlag.negotiated)
        assertEquals(ProtocolState.UNKNOWN, withoutFlag.pps)
        assertEquals(ProtocolState.UNKNOWN, withoutFlag.pd)
        assertEquals(ProtocolState.UNKNOWN, withoutFlag.qc)

        val withFlag = ProtocolDetector.detect(
            ProtocolSignals(wiredChargingPossible = true, candidates = candidates, pdFlag = true),
        )
        assertEquals(NegotiatedProtocol.PD, withFlag.negotiated)
        assertEquals(ProtocolState.ACTIVE, withFlag.pd)
        assertEquals(ProtocolState.INACTIVE, withFlag.pps)
        assertEquals(ProtocolState.INACTIVE, withFlag.qc)
        assertTrue(withFlag.summary!!.contains("PD"))
    }

    @Test
    fun `qualcomm tokens map to QC modes`() {
        val hvdcp3 = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("real_type", "USB_HVDCP_3", "usb/real_type")),
            ),
        )
        assertEquals(NegotiatedProtocol.QC_3, hvdcp3.negotiated)
        assertEquals("Quick Charge 3.0", hvdcp3.negotiatedLabel)
        assertEquals(ProtocolState.ACTIVE, hvdcp3.qc)
        assertEquals(ProtocolState.INACTIVE, hvdcp3.pps)
        assertEquals(ProtocolState.INACTIVE, hvdcp3.pd)

        val hvdcp35 = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("usb_type", "HVDCP_3P5", "usb/usb_type")),
            ),
        )
        assertEquals(NegotiatedProtocol.QC_3_PLUS, hvdcp35.negotiated)
        assertEquals("Quick Charge 3+", hvdcp35.negotiatedLabel)
        assertEquals(ProtocolState.ACTIVE, hvdcp35.qc)

        val generic = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("type", "USB_HVDCP", "usb/type")),
            ),
        )
        assertEquals(NegotiatedProtocol.QC, generic.negotiated)
        assertEquals("Quick Charge 2.0/3.0", generic.negotiatedLabel)
        assertEquals(ProtocolState.ACTIVE, generic.qc)
    }

    @Test
    fun `programmable online flag is treated as PPS evidence when no node contradicts it`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                usbOnline = 2,
                extraEvidence = listOf("usb/online = 2"),
            ),
        )

        assertEquals(NegotiatedProtocol.PPS, info.negotiated)
        assertEquals(ProtocolState.ACTIVE, info.pps)
        assertEquals(ProtocolState.ACTIVE, info.pd)
        assertEquals(ProtocolState.UNKNOWN, info.qc)
        assertEquals("USB PD PPS", info.negotiatedLabel)
        assertTrue(info.summary!!.contains("online = 2"))
    }

    @Test
    fun `online programmable hint upgrades a generic PD node but not a fixed AVS node`() {
        val pd = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("usb_type", "PD", "usb/usb_type")),
                usbOnline = 2,
            ),
        )
        assertEquals(NegotiatedProtocol.PPS, pd.negotiated)
        assertEquals(ProtocolState.ACTIVE, pd.pps)
        assertEquals("USB PD PPS", pd.negotiatedLabel)
        assertTrue(pd.summary!!.contains("programmable"))

        val avs = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("usb_type", "PD_SPR_AVS", "usb/usb_type")),
                usbOnline = 2,
            ),
        )
        assertEquals(NegotiatedProtocol.PD_AVS, avs.negotiated)
        assertEquals(ProtocolState.INACTIVE, avs.pps)
        assertEquals(ProtocolState.ACTIVE, avs.pd)
        assertEquals("USB PD AVS", avs.negotiatedLabel)
    }

    @Test
    fun `explicit PPS flag upgrades a fixed PD reading`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("usb_type", "PD", "usb/usb_type")),
                ppsFlag = true,
            ),
        )
        assertEquals(NegotiatedProtocol.PPS, info.negotiated)
        assertEquals(ProtocolState.ACTIVE, info.pps)
        assertEquals(ProtocolState.ACTIVE, info.pd)
        assertEquals(ProtocolState.INACTIVE, info.qc)
        assertEquals("USB PD PPS", info.negotiatedLabel)
        assertTrue(info.summary!!.contains("PPS flag"))
    }

    @Test
    fun `PPS flag does not override a clearly different primary protocol`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("usb_type", "USB_HVDCP_3", "usb/usb_type")),
                ppsFlag = true,
            ),
        )
        assertEquals(NegotiatedProtocol.QC_3, info.negotiated)
        assertEquals(ProtocolState.INACTIVE, info.pps)
        assertEquals(ProtocolState.ACTIVE, info.qc)
    }

    @Test
    fun `legacy DCP charger reports all fast modes inactive`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                candidates = listOf(ProtocolCandidate("real_type", "USB_DCP", "usb/real_type")),
            ),
        )
        assertEquals(NegotiatedProtocol.DCP, info.negotiated)
        assertEquals("BC 1.2 DCP", info.negotiatedLabel)
        assertEquals(ProtocolState.INACTIVE, info.pps)
        assertEquals(ProtocolState.INACTIVE, info.pd)
        assertEquals(ProtocolState.INACTIVE, info.qc)
    }

    @Test
    fun `unplugged or wireless means no protocol can be active`() {
        val unplugged = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = false,
                candidates = listOf(ProtocolCandidate("usb_type", "PD_PPS", "usb/usb_type")),
            ),
        )
        assertEquals(NegotiatedProtocol.UNKNOWN, unplugged.negotiated)
        assertEquals(ProtocolState.INACTIVE, unplugged.pps)
        assertEquals(ProtocolState.INACTIVE, unplugged.pd)
        assertEquals(ProtocolState.INACTIVE, unplugged.qc)
        assertNull(unplugged.summary)
        assertNull(unplugged.estimate)
        assertTrue(unplugged.hasProtocolData)
    }

    @Test
    fun `only online one gives evidence but no protocol conclusion`() {
        val info = ProtocolDetector.detect(
            ProtocolSignals(
                wiredChargingPossible = true,
                extraEvidence = listOf("usb/online = 1"),
            ),
        )
        assertEquals(NegotiatedProtocol.UNKNOWN, info.negotiated)
        assertEquals(ProtocolState.UNKNOWN, info.pps)
        assertEquals(ProtocolState.UNKNOWN, info.pd)
        assertEquals(ProtocolState.UNKNOWN, info.qc)
        assertTrue(info.hasProtocolData)
        assertNotNull(info.summary)
        assertTrue(info.summary!!.contains("not identified"))
    }

    @Test
    fun `token selection and classification cover common kernel values`() {
        assertEquals("PD_PPS", ProtocolDetector.selectToken("[PD_PPS] SDP DCP CDP"))
        assertEquals("high-speed", ProtocolDetector.selectToken("  high-speed\n"))
        assertEquals("SDP", ProtocolDetector.selectToken("SDP"))

        val cases = mapOf(
            "PD_PPS" to NegotiatedProtocol.PPS,
            "PD_PPS_SPR_AVS" to NegotiatedProtocol.PPS,
            "PD_SPR_AVS" to NegotiatedProtocol.PD_AVS,
            "USB_HVDCP_3P5" to NegotiatedProtocol.QC_3_PLUS,
            "USB_HVDCP_3" to NegotiatedProtocol.QC_3,
            "USB_HVDCP" to NegotiatedProtocol.QC,
            "PD" to NegotiatedProtocol.PD,
            "USB_PD_DRP" to NegotiatedProtocol.PD,
            "USB_DCP" to NegotiatedProtocol.DCP,
            "USB_CDP" to NegotiatedProtocol.CDP,
            "USB" to NegotiatedProtocol.SDP,
            "USB_C" to NegotiatedProtocol.USB_C,
            "USB_FLOAT" to NegotiatedProtocol.USB_FLOAT,
            "DASH" to NegotiatedProtocol.PROPRIETARY,
            "USB_PROPRIETARY" to NegotiatedProtocol.PROPRIETARY,
            "APPLE_BRICK_ID" to NegotiatedProtocol.APPLE,
            "Wireless" to NegotiatedProtocol.WIRELESS,
        )
        for ((raw, expected) in cases) {
            assertEquals("raw=$raw", expected, ProtocolDetector.classify(raw))
        }

        assertNull(ProtocolDetector.classify("Unknown"))
        assertNull(ProtocolDetector.classify("N/A"))
        assertNull(ProtocolDetector.classify("something-else"))
        assertNull(ProtocolDetector.classify(""))
    }

    @Test
    fun `proprietary tokens get friendly labels`() {
        assertEquals(
            "Dash Charge",
            ProtocolDetector.labelFor(NegotiatedProtocol.PROPRIETARY, "DASH"),
        )
        assertEquals(
            "SuperVOOC",
            ProtocolDetector.labelFor(NegotiatedProtocol.PROPRIETARY, "USB_SUPERVOOC"),
        )
        assertEquals(
            "USB PD (dual-role)",
            ProtocolDetector.labelFor(NegotiatedProtocol.PD, "PD_DRP"),
        )
        assertFalse(ProtocolDetector.labelFor(NegotiatedProtocol.DCP, "USB_DCP").contains("PD"))
    }
}
