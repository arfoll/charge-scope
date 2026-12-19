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
import android.hardware.usb.UsbManager
import java.util.Locale

/**
 * Reads the data side of the USB connection: whether the phone is attached to a host such as a PC,
 * which USB functions (MTP, PTP, ADB, tethering, ...) are active, and — when the kernel allows
 * it — the negotiated UDC link speed and Type-C data role.
 *
 * Mode/role inference comes from Android's sticky `USB_STATE` broadcast, which is delivered by the
 * system even though its constants are not in the public SDK. Link speed has no public Android
 * API at all, so it is read from `/sys/class/udc/<name>/current_speed` when readable and
 * otherwise reported as unavailable (never guessed).
 */
internal data class KernelUsbData(
    val linkSpeed: UsbLinkSpeed? = null,
    val dataRole: UsbDataRole? = null,
    val evidence: List<String> = emptyList(),
)

class UsbDataProbe(
    context: Context,
    private val reader: SysfsReader = FileSysfsReader(),
    private val udcBase: String = "/sys/class/udc",
    private val typecBase: String = "/sys/class/typec",
) {
    private val appContext = context.applicationContext
    private val usbManager by lazy {
        appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    }

    fun probe(kernelReader: SysfsReader = reader): UsbDataInfo {
        val kernel = probeKernelReader(kernelReader, udcBase, typecBase)
        val evidence = kernel.evidence.toMutableList()
        val sticky = readUsbStateIntent()

        if (sticky == null) {
            val hostCount = hostDeviceCount(force = true)
            evidence += "USB_STATE sticky broadcast unavailable"
            return UsbDataInfo(
                usbStateAvailable = false,
                connected = false,
                configured = false,
                hostMode = hostCount > 0,
                hostDeviceCount = hostCount,
                linkSpeed = kernel.linkSpeed,
                role = kernel.dataRole ?: if (hostCount > 0) UsbDataRole.HOST else UsbDataRole.UNKNOWN,
                roleFromKernel = kernel.dataRole != null,
                evidence = evidence,
            )
        }

        val connected = sticky.getBooleanExtra(EXTRA_CONNECTED, false)
        val configured = sticky.getBooleanExtra(EXTRA_CONFIGURED, false)
        val hostMode = sticky.getBooleanExtra(EXTRA_HOST_CONNECTED, false)
        val unlocked = if (sticky.hasExtra(EXTRA_UNLOCKED)) {
            sticky.getBooleanExtra(EXTRA_UNLOCKED, false)
        } else {
            null
        }
        val functions = UsbFunction.entries.filter { function ->
            sticky.getBooleanExtra(function.key, false)
        }.toSet()

        evidence += "usb_state: connected=$connected configured=$configured host_connected=$hostMode"
        if (functions.isNotEmpty()) {
            evidence += "usb_state functions: ${functions.joinToString(", ") { it.key }}"
        }
        if (unlocked != null) evidence += "usb_state unlocked=$unlocked"

        val hostCount = if (hostMode) hostDeviceCount(force = true) else 0
        val role = kernel.dataRole ?: when {
            hostMode -> UsbDataRole.HOST
            connected && configured -> UsbDataRole.DEVICE
            else -> UsbDataRole.UNKNOWN
        }
        // A stale UDC speed from an earlier connection should not be shown when no data link is
        // configured. On OTG host ports the UDC speed is not the host link speed either.
        val dataConfigured = !hostMode && configured && functions.isNotEmpty()
        val linkSpeed = if (dataConfigured) kernel.linkSpeed else null

        return UsbDataInfo(
            usbStateAvailable = true,
            connected = connected,
            configured = configured,
            hostMode = hostMode,
            functions = functions,
            dataUnlocked = unlocked,
            hostDeviceCount = hostCount,
            linkSpeed = linkSpeed,
            role = role,
            roleFromKernel = kernel.dataRole != null,
            evidence = evidence,
        )
    }

    private fun readUsbStateIntent(): Intent? = runCatching {
        appContext.registerReceiver(null, IntentFilter(ACTION_USB_STATE))
    }.getOrNull()

    private fun hostDeviceCount(force: Boolean): Int {
        if (!force) return 0
        return runCatching { usbManager?.deviceList?.size ?: 0 }.getOrDefault(0)
    }

    companion object {
        // Values from AOSP UsbManager (hidden @SystemApi constants, stable since Android 6).
        const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        const val API_HINT_USB_BANDWIDTH = "usb_bandwidth_mbps"
        private const val EXTRA_CONNECTED = "connected"
        private const val EXTRA_CONFIGURED = "configured"
        private const val EXTRA_HOST_CONNECTED = "host_connected"
        private const val EXTRA_UNLOCKED = "unlocked"

        /**
         * Pure kernel-side probe shared by the normal path and the privileged Shizuku dump.
         * Reads UDC link speed and Type-C data role from the supplied [kernelReader].
         */
        internal fun probeKernelReader(
            kernelReader: SysfsReader,
            udcBase: String = "/sys/class/udc",
            typecBase: String = "/sys/class/typec",
        ): KernelUsbData {
            val evidence = mutableListOf<String>()

            var linkSpeed: UsbLinkSpeed? = null
            val udcNames = kernelReader.list(udcBase).orEmpty().filter { it.isNotBlank() }.sorted()
            for (name in udcNames) {
                val raw = kernelReader.read("$udcBase/$name/current_speed") ?: continue
                evidence += "udc/$name/current_speed = $raw"
                linkSpeed = parseLinkSpeed(raw)
                if (linkSpeed != null) break
            }

            // On devices where SELinux blocks the UDC node even from the helper, fall back to
            // the hidden UsbManager bandwidth value if the privileged helper could read it.
            if (linkSpeed == null) {
                val bandwidth = kernelReader.readApiHint(API_HINT_USB_BANDWIDTH)
                val parsed = bandwidth?.let(::parseUsbManagerBandwidth)
                if (bandwidth != null && parsed != null) {
                    evidence += "UsbManager.getUsbBandwidthMbps = $bandwidth"
                    linkSpeed = parsed
                }
            }

            var dataRole: UsbDataRole? = null
            val ports = kernelReader.list(typecBase).orEmpty()
                .filter { it.startsWith("port") }
                .sorted()
            for (port in ports) {
                val raw = kernelReader.read("$typecBase/$port/data_role") ?: continue
                evidence += "typec/$port/data_role = $raw"
                val token = ProtocolDetector.selectToken(raw).lowercase(Locale.ROOT)
                dataRole = when (token) {
                    "device", "ufp" -> UsbDataRole.DEVICE
                    "host", "dfp" -> UsbDataRole.HOST
                    else -> null
                }
                if (dataRole != null) break
            }

            return KernelUsbData(linkSpeed = linkSpeed, dataRole = dataRole, evidence = evidence)
        }

        /**
         * Map a Linux UDC `current_speed` token to a USB marketing name and bit rate. Returns null
         * for "unknown" or blank values so the UI can say the speed is not available.
         */
        fun parseLinkSpeed(raw: String): UsbLinkSpeed? {
            val token = raw.trim().lowercase(Locale.ROOT)
            if (token.isEmpty() || token == "unknown" || token == "not attached") return null
            val display = raw.trim()
            return when {
                "gen2x2" in token || "20gb" in token || "20g" in token ->
                    UsbLinkSpeed("USB 3.2 Gen 2×2", "20 Gbps", "SuperSpeed+ 20G", display)

                "gen2" in token || "10gb" in token || "10g" in token ->
                    UsbLinkSpeed("USB 3.2 Gen 2", "10 Gbps", "SuperSpeed+ 10G", display)

                "super-speed-plus" in token ->
                    UsbLinkSpeed("USB 3.2 Gen 2", "10 Gbps", "SuperSpeed+", display)

                "super-speed" in token || "5gb" in token || "5g" in token ->
                    UsbLinkSpeed("USB 3.2 Gen 1", "5 Gbps", "SuperSpeed", display)

                "high-speed" in token ->
                    UsbLinkSpeed("USB 2.0", "480 Mbps", "High Speed", display)

                "full-speed" in token ->
                    UsbLinkSpeed("USB 1.1", "12 Mbps", "Full Speed", display)

                "low-speed" in token ->
                    UsbLinkSpeed("USB 1.1", "1.5 Mbps", "Low Speed", display)

                else -> UsbLinkSpeed("USB", display, "Link speed", display)
            }
        }

        /**
         * Map the return value of the hidden/system `UsbManager.getUsbBandwidthMbps()` call
         * (attempted inside the Shizuku UserService) to a human-readable link speed. AOSP uses
         * 2 / 12 / 480 / 5120 / 10240 / 20480 / 40960; 5000/10000/20000/40000 are accepted too for
         * builds or wrappers that expose plain Mbps. Unknown (-1) and other values return null.
         */
        fun parseUsbManagerBandwidth(raw: String): UsbLinkSpeed? {
            val value = raw.trim().toIntOrNull() ?: return null
            return when (value) {
                2 -> UsbLinkSpeed("USB 1.1", "1.5 Mbps", "Low Speed", "UsbManager=$value")
                12 -> UsbLinkSpeed("USB 1.1", "12 Mbps", "Full Speed", "UsbManager=$value")
                480 -> UsbLinkSpeed("USB 2.0", "480 Mbps", "High Speed", "UsbManager=$value")
                5000, 5120 -> UsbLinkSpeed("USB 3.2 Gen 1", "5 Gbps", "SuperSpeed", "UsbManager=$value")
                10000, 10240 -> UsbLinkSpeed("USB 3.2 Gen 2", "10 Gbps", "SuperSpeed+", "UsbManager=$value")
                20000, 20480 -> UsbLinkSpeed("USB 3.2 Gen 2×2", "20 Gbps", "SuperSpeed+ 20G", "UsbManager=$value")
                40000, 40960 -> UsbLinkSpeed("USB4", "40 Gbps", "40G", "UsbManager=$value")
                else -> null
            }
        }
    }
}
