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

package dev.chargescope.app.privileged

import android.content.Context
import android.hardware.usb.UsbManager
import androidx.annotation.Keep
import dev.chargescope.app.IChargeKernelService
import dev.chargescope.app.data.KernelDumpCodec
import dev.chargescope.app.data.KernelDumpCollector
import dev.chargescope.app.data.UsbDataProbe
import java.io.File

/**
 * Optional Shizuku UserService. Shizuku starts this class in a separate process using the
 * identity of its backend: shell/ADB (UID 2000) or root/Sui (UID 0). In that process the normal
 * SELinux restrictions on `/sys/class/power_supply`, `/sys/class/udc` and `/sys/class/typec` may
 * not apply, so it can read charger protocol and USB link data that the app process cannot.
 *
 * It also makes a best-effort call to the hidden/system `UsbManager.getUsbBandwidthMbps()` API
 * when a Context is available (Shizuku v13+). If the device build has that API, the flag enabled
 * and the backend has MANAGE_USB, the negotiated link speed is returned as a separate hint; if
 * any of those fail, the call is simply skipped. No hidden API runs in the app process.
 *
 * This class is loaded by name from the APK by Shizuku, so both constructors are kept from R8.
 */
class ChargeKernelService : IChargeKernelService.Stub {
    private var appContext: Context? = null

    @Keep
    constructor() : super()

    @Keep
    constructor(context: Context) : super() {
        appContext = context
    }

    override fun destroy() {
        System.exit(0)
    }

    override fun readKernelDump(): String {
        val dump = KernelDumpCollector.collect(
            read = ::readFile,
            list = ::listDirectory,
        ).copy(usbManager = readUsbManagerHints())
        return KernelDumpCodec.encode(dump)
    }

    /**
     * Best-effort hidden system API path for USB link speed. Runs only inside the privileged
     * helper process, where Shizuku does not apply non-SDK API restrictions.
     */
    private fun readUsbManagerHints(): Map<String, String> {
        val context = appContext ?: return emptyMap()
        return try {
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
                ?: return emptyMap()
            val bandwidth = try {
                val method = usbManager.javaClass.getMethod("getUsbBandwidthMbps")
                (method.invoke(usbManager) as? Number)?.toInt()
            } catch (_: Throwable) {
                null
            }
            if (bandwidth != null && bandwidth >= 0) {
                mapOf(UsbDataProbe.API_HINT_USB_BANDWIDTH to bandwidth.toString())
            } else {
                emptyMap()
            }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun readFile(path: String): String? = try {
        val file = File(path)
        if (!file.exists() || !file.canRead()) {
            null
        } else {
            file.bufferedReader().use { it.readLine() }?.trim()?.takeIf { it.isNotEmpty() }
        }
    } catch (_: Throwable) {
        null
    }

    private fun listDirectory(path: String): List<String>? = try {
        File(path).list()?.toList()
    } catch (_: Throwable) {
        null
    }
}
