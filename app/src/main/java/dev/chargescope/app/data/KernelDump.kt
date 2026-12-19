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

import java.util.Base64

/**
 * A serializable snapshot of selected kernel power_supply, USB device controller (UDC) and
 * Type-C sysfs attributes. It is produced in the optional privileged Shizuku UserService process
 * (shell or root identity) and consumed in the app process, bypassing SELinux restrictions that
 * normally block untrusted apps from reading those nodes directly.
 */
data class KernelDump(
    val powerSupply: Map<String, Map<String, String>> = emptyMap(),
    val udc: Map<String, Map<String, String>> = emptyMap(),
    val typec: Map<String, Map<String, String>> = emptyMap(),
    /**
     * Optional hints from hidden Android system APIs invoked inside the privileged helper, e.g.
     * `usb_bandwidth_mbps` from `UsbManager.getUsbBandwidthMbps()`. Empty when unavailable.
     */
    val usbManager: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = powerSupply.isEmpty() && udc.isEmpty() && typec.isEmpty() && usbManager.isEmpty()

    val entryCount: Int
        get() = powerSupply.values.sumOf { it.size } +
            udc.values.sumOf { it.size } +
            typec.values.sumOf { it.size } +
            usbManager.size
}

/**
 * Wire format between the Shizuku UserService and the app:
 *
 * ```
 * CSK1
 * PS <base64(name)> <base64(attr)> <base64(value)>
 * UDC <base64(name)> <base64(attr)> <base64(value)>
 * TYPEC <base64(name)> <base64(attr)> <base64(value)>
 * USB <base64(attr)> <base64(value)>
 * END
 * ```
 *
 * Base64 keeps values containing spaces or brackets (for example "[PD_PPS] SDP DCP CDP") intact.
 */
object KernelDumpCodec {
    const val HEADER = "CSK1"
    const val END = "END"
    private const val TAG_PS = "PS"
    private const val TAG_UDC = "UDC"
    private const val TAG_TYPEC = "TYPEC"
    private const val TAG_USB = "USB"
    private const val MAX_VALUE_CHARS = 512

    fun encode(dump: KernelDump): String {
        val builder = StringBuilder()
        builder.append(HEADER).append('\n')
        appendSection(builder, TAG_PS, dump.powerSupply)
        appendSection(builder, TAG_UDC, dump.udc)
        appendSection(builder, TAG_TYPEC, dump.typec)
        for ((attribute, value) in dump.usbManager) {
            builder.append(TAG_USB).append(' ')
                .append(encodeField(attribute)).append(' ')
                .append(encodeField(value)).append('\n')
        }
        builder.append(END).append('\n')
        return builder.toString()
    }

    /** Returns null when [text] is not a CSK1 dump. Malformed lines are ignored. */
    fun decode(text: String): KernelDump? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != HEADER) return null

        val powerSupply = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val udc = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val typec = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val usbManager = LinkedHashMap<String, String>()

        for (line in lines.drop(1)) {
            if (line == END) break
            if (line.startsWith("$TAG_USB ")) {
                val parts = line.split(' ', limit = 3)
                if (parts.size != 3) continue
                val attribute = decodeField(parts[1]) ?: continue
                val value = decodeField(parts[2]) ?: continue
                if (attribute.isNotEmpty()) usbManager[attribute] = value
                continue
            }
            val parts = line.split(' ', limit = 4)
            if (parts.size != 4) continue
            val section = when (parts[0]) {
                TAG_PS -> powerSupply
                TAG_UDC -> udc
                TAG_TYPEC -> typec
                else -> continue
            }
            val name = decodeField(parts[1]) ?: continue
            val attribute = decodeField(parts[2]) ?: continue
            val value = decodeField(parts[3]) ?: continue
            if (name.isEmpty() || attribute.isEmpty() || '/' in name || '/' in attribute) continue
            section.getOrPut(name) { LinkedHashMap() }[attribute] = value
        }
        return KernelDump(
            powerSupply = powerSupply.mapValues { it.value.toMap() },
            udc = udc.mapValues { it.value.toMap() },
            typec = typec.mapValues { it.value.toMap() },
            usbManager = usbManager.toMap(),
        )
    }

    private fun appendSection(
        builder: StringBuilder,
        tag: String,
        section: Map<String, Map<String, String>>,
    ) {
        for ((name, attributes) in section) {
            for ((attribute, value) in attributes) {
                builder.append(tag).append(' ')
                    .append(encodeField(name)).append(' ')
                    .append(encodeField(attribute)).append(' ')
                    .append(encodeField(value)).append('\n')
            }
        }
    }

    private fun encodeField(value: String): String =
        Base64.getEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decodeField(encoded: String): String? = try {
        val bytes = Base64.getDecoder().decode(encoded)
        String(bytes, Charsets.UTF_8).take(MAX_VALUE_CHARS)
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * Reads the intersected kernel filesystem from a [KernelDump] instead of touching real sysfs.
 * The paths mirror the real sysfs layout so all existing probes can run unchanged on privileged
 * data.
 */
class DumpSysfsReader(
    private val dump: KernelDump,
    private val basePath: String = "/sys/class/power_supply",
    private val udcBase: String = "/sys/class/udc",
    private val typecBase: String = "/sys/class/typec",
) : SysfsReader {
    override fun read(path: String): String? = when {
        path.startsWith("$basePath/") -> lookup(dump.powerSupply, "$basePath/", path)
        path.startsWith("$udcBase/") -> lookup(dump.udc, "$udcBase/", path)
        path.startsWith("$typecBase/") -> lookup(dump.typec, "$typecBase/", path)
        else -> null
    }

    override fun list(path: String): List<String>? = when (path) {
        basePath -> dump.powerSupply.keys.toList()
        udcBase -> dump.udc.keys.toList()
        typecBase -> dump.typec.keys.toList()
        else -> null
    }

    override fun readApiHint(name: String): String? = dump.usbManager[name]

    private fun lookup(section: Map<String, Map<String, String>>, prefix: String, path: String): String? {
        val rest = path.removePrefix(prefix)
        val slash = rest.indexOf('/')
        if (slash <= 0 || slash == rest.length - 1) return null
        val name = rest.substring(0, slash)
        val attribute = rest.substring(slash + 1)
        if ('/' in attribute) return null
        return section[name]?.get(attribute)
    }
}

/**
 * Collects the attributes Charge Scope needs from kernel sysfs. It is pure so the exact same code
 * can be unit-tested and executed inside the privileged Shizuku UserService.
 */
object KernelDumpCollector {
    val POWER_SUPPLY_ATTRS = listOf(
        "type", "online", "usb_type", "real_type", "charger_type", "pd_active", "pps_active",
        "pps_enable", "voltage_now", "current_now", "voltage_max", "current_max",
        "input_current_limit", "input_power_limit", "temp", "capacity", "cycle_count",
    )
    val UDC_ATTRS = listOf("current_speed", "maximum_speed")
    val TYPEC_ATTRS = listOf("data_role")

    private val FALLBACK_POWER_SUPPLY_NAMES = listOf(
        "battery", "usb", "usb_port", "pc_port", "charger", "main", "ac", "wireless",
        "qcom-battmgr-bat", "qcom-battmgr-usb", "bms",
    )
    private val TYPEC_PORT_NAME = Regex("port\\d+")

    fun collect(
        read: (path: String) -> String?,
        list: (path: String) -> List<String>?,
    ): KernelDump = KernelDump(
        powerSupply = collectSection(
            read = read,
            list = list,
            base = "/sys/class/power_supply",
            fallbackNames = FALLBACK_POWER_SUPPLY_NAMES,
            attributes = POWER_SUPPLY_ATTRS,
        ),
        udc = collectSection(
            read = read,
            list = list,
            base = "/sys/class/udc",
            fallbackNames = emptyList(),
            attributes = UDC_ATTRS,
        ),
        typec = collectSection(
            read = read,
            list = list,
            base = "/sys/class/typec",
            fallbackNames = emptyList(),
            attributes = TYPEC_ATTRS,
            nameFilter = { TYPEC_PORT_NAME.matches(it) },
        ),
    )

    private fun collectSection(
        read: (String) -> String?,
        list: (String) -> List<String>?,
        base: String,
        fallbackNames: List<String>,
        attributes: List<String>,
        nameFilter: (String) -> Boolean = { true },
    ): Map<String, Map<String, String>> {
        val names = (list(base).orEmpty() + fallbackNames)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(".") && '/' !in it && nameFilter(it) }
            .distinct()
            .take(32)
        val result = LinkedHashMap<String, Map<String, String>>()
        for (name in names) {
            val values = LinkedHashMap<String, String>()
            for (attribute in attributes) {
                val value = read("$base/$name/$attribute")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: continue
                values[attribute] = value.take(512)
            }
            if (values.isNotEmpty()) result[name] = values.toMap()
        }
        return result
    }
}
