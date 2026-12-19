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
import dev.chargescope.app.data.UsbDataRole
import dev.chargescope.app.data.UsbFunction

/** Display order: main transfer function first, debugging last. */
private val FUNCTION_ORDER = listOf(
    UsbFunction.RNDIS,
    UsbFunction.NCM,
    UsbFunction.MTP,
    UsbFunction.PTP,
    UsbFunction.UVC,
    UsbFunction.MIDI,
    UsbFunction.AUDIO_SOURCE,
    UsbFunction.ACCESSORY,
    UsbFunction.ADB,
)

data class UsbDataPresentation(
    val chip: String,
    val chipActive: Boolean,
    val headline: String,
    val detail: String,
    val speedValue: String,
    val speedCaption: String,
    val roleValue: String,
    val roleCaption: String,
)

/** Turn raw USB data probe results into the strings shown on the "USB DATA" card. */
fun UsbDataInfo.present(): UsbDataPresentation {
    val ordered = functions.sortedBy { function ->
        FUNCTION_ORDER.indexOf(function).let { if (it < 0) FUNCTION_ORDER.size else it }
    }

    val chip = when {
        hasDataLink -> "DATA LINK"
        !usbStateAvailable -> "NOT REPORTED"
        hostMode || connected -> "NO DATA"
        else -> "NOT CONNECTED"
    }

    val headline: String
    val detail: String
    when {
        hasDataLink && hostMode -> {
            headline = "Host mode"
            detail = if (hostDeviceCount > 0) {
                "$hostDeviceCount USB device${if (hostDeviceCount == 1) "" else "s"} attached as host"
            } else {
                "No downstream USB devices detected"
            }
        }

        hasDataLink -> {
            headline = ordered.joinToString(" + ") { it.shortLabel }
            val descriptions = ordered.map { it.description }.distinct().joinToString(" + ")
            val suffix = when (role) {
                UsbDataRole.DEVICE -> " · connected to a USB host"
                UsbDataRole.HOST -> " · host mode"
                UsbDataRole.UNKNOWN -> ""
            }
            val lockNote = if (dataUnlocked == false &&
                (UsbFunction.MTP in functions || UsbFunction.PTP in functions)
            ) {
                " · file access locked until unlock"
            } else {
                ""
            }
            detail = "$descriptions$suffix$lockNote"
        }

        hostMode -> {
            headline = "Host mode"
            detail = "No downstream USB devices detected"
        }

        !usbStateAvailable -> {
            headline = "Not reported"
            detail = "USB data state is not exposed by this device"
        }

        connected -> {
            headline = "Charging only"
            detail = "No data functions active"
        }

        else -> {
            headline = "Not connected"
            detail = "No USB data connection"
        }
    }

    val speedValue: String
    val speedCaption: String
    val linkSpeed = linkSpeed
    when {
        !hasDataLink -> {
            speedValue = DASH
            speedCaption = "No active data link"
        }
        linkSpeed != null -> {
            speedValue = linkSpeed.version
            speedCaption = "${linkSpeed.rate} · ${linkSpeed.speedClass}"
        }
        else -> {
            speedValue = "Not exposed"
            speedCaption = "Kernel UDC speed unavailable"
        }
    }

    val roleValue = when (role) {
        UsbDataRole.DEVICE -> "Device"
        UsbDataRole.HOST -> "Host"
        UsbDataRole.UNKNOWN -> DASH
    }
    val roleCaption = when (role) {
        UsbDataRole.DEVICE -> "Phone is the USB peripheral"
        UsbDataRole.HOST -> "Phone is the USB host"
        UsbDataRole.UNKNOWN -> "Not reported"
    }

    return UsbDataPresentation(
        chip = chip,
        chipActive = hasDataLink,
        headline = headline,
        detail = detail,
        speedValue = speedValue,
        speedCaption = speedCaption,
        roleValue = roleValue,
        roleCaption = roleCaption,
    )
}
