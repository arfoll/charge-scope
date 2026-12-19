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

/** USB device-mode functions advertised by Android's sticky USB state broadcast. */
enum class UsbFunction(val key: String, val shortLabel: String, val description: String) {
    RNDIS("rndis", "RNDIS", "USB tethering"),
    NCM("ncm", "NCM", "USB tethering"),
    MTP("mtp", "MTP", "File transfer"),
    PTP("ptp", "PTP", "Photo transfer"),
    UVC("uvc", "UVC", "Webcam"),
    MIDI("midi", "MIDI", "MIDI"),
    AUDIO_SOURCE("audio_source", "Audio", "Audio source"),
    ACCESSORY("accessory", "Accessory", "Accessory"),
    ADB("adb", "ADB", "ADB debugging"),
}

enum class UsbDataRole(val label: String) {
    DEVICE("Device"),
    HOST("Host"),
    UNKNOWN("Unknown"),
}

/** A link speed parsed from a kernel UDC `current_speed` node. */
data class UsbLinkSpeed(
    /** e.g. "USB 3.2 Gen 2", "USB 2.0", "USB 1.1". */
    val version: String,
    /** e.g. "10 Gbps", "480 Mbps". */
    val rate: String,
    /** e.g. "SuperSpeed+", "High Speed". */
    val speedClass: String,
    /** The raw kernel token, kept for evidence/debugging, e.g. "super-speed-plus". */
    val raw: String,
)

/**
 * Data-side USB connection state, separate from charging. On a phone this normally means the
 * phone is acting as a USB device (peripheral) attached to a PC or other USB host.
 *
 * [connected], [configured], [functions] and [dataUnlocked] come from Android's sticky
 * `android.hardware.usb.action.USB_STATE` broadcast. [linkSpeed] and a direct [role] come from
 * kernel UDC/Type-C nodes, which many retail devices block from apps.
 */
data class UsbDataInfo(
    /** True when the USB_STATE sticky broadcast could be read on this device. */
    val usbStateAvailable: Boolean = false,
    /** A USB host/port is attached at the UDC level (may be charging-only). */
    val connected: Boolean = false,
    /** The USB data link is enumerated/configured by a host. */
    val configured: Boolean = false,
    /** The phone is acting as a USB host (OTG) instead of a peripheral. */
    val hostMode: Boolean = false,
    val functions: Set<UsbFunction> = emptySet(),
    /** `unlocked` extra: file access is allowed while the phone is unlocked. Null when unknown. */
    val dataUnlocked: Boolean? = null,
    /** Number of downstream devices when the phone is in host mode. */
    val hostDeviceCount: Int = 0,
    /** Directly read link speed, when kernel UDC nodes are readable. */
    val linkSpeed: UsbLinkSpeed? = null,
    val role: UsbDataRole = UsbDataRole.UNKNOWN,
    /** True when [role] came from a kernel Type-C node rather than being inferred from USB_STATE. */
    val roleFromKernel: Boolean = false,
    /** Raw lines for the "About readings" sheet. */
    val evidence: List<String> = emptyList(),
) {
    /** True when a real data connection (not just charging) is active. */
    val hasDataLink: Boolean
        get() = (connected && configured && functions.isNotEmpty()) || (hostMode && hostDeviceCount > 0)
}
