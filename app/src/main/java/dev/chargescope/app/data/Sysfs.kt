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

import java.io.File
import kotlin.math.abs

/** Read-only abstraction over sysfs so the probe can be unit-tested on the JVM. */
interface SysfsReader {
    fun read(path: String): String?
    fun list(path: String): List<String>?

    /**
     * Optional hint produced by the privileged helper from a hidden Android API rather than a
     * sysfs file. Only [DumpSysfsReader] returns values; ordinary app-side reads have none.
     */
    fun readApiHint(name: String): String? = null
}

class FileSysfsReader : SysfsReader {
    override fun read(path: String): String? = try {
        val file = File(path)
        if (!file.exists() || !file.canRead()) {
            null
        } else {
            file.bufferedReader().use { reader -> reader.readLine() }?.trim()?.takeIf { it.isNotEmpty() }
        }
    } catch (_: Throwable) {
        // SELinux denials, disappearing supplies and vendor oddities all end up here.
        null
    }

    override fun list(path: String): List<String>? = try {
        val dir = File(path)
        if (dir.isDirectory && dir.canRead()) dir.list()?.toList() else null
    } catch (_: Throwable) {
        null
    }
}

/**
 * Unit-tolerant parsers for kernel power_supply attributes. The kernel ABI specifies microvolts,
 * microamps, microwatts and tenths of a degree Celsius, but some vendor kernels publish
 * millivolts / milliamps / milliwatts or millidegrees instead. Values are classified by magnitude.
 */
object SysfsParse {
    private const val UA_THRESHOLD = 100_000.0
    private const val UW_THRESHOLD = 100_000.0

    fun number(raw: String?): Double? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return text.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun int(raw: String?): Int? = number(raw)?.let { value ->
        if (value >= Int.MIN_VALUE && value <= Int.MAX_VALUE) value.toInt() else null
    }

    fun bool(raw: String?): Boolean? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it != 0 }
        return when (text) {
            "true", "yes", "on", "enabled", "active", "1" -> true
            "false", "no", "off", "disabled", "inactive", "0" -> false
            else -> null
        }
    }

    /** Convert a voltage node to volts. Accepts microvolts, millivolts or volts. */
    fun voltageV(raw: String?, minV: Double = 0.5, maxV: Double = 60.0): Double? {
        val value = number(raw) ?: return null
        val magnitude = abs(value)
        val volts = when {
            magnitude >= 100_000.0 -> value / 1_000_000.0
            magnitude >= 1_000.0 -> value / 1_000.0
            else -> value
        }
        return volts.takeIf { it.isFinite() && it >= minV && it <= maxV }
    }

    /** Convert a current node to amps. Accepts microamps or milliamps; sign is preserved. */
    fun currentA(raw: String?, maxAbsA: Double = 50.0): Double? {
        val value = number(raw) ?: return null
        val magnitude = abs(value)
        val amps = if (magnitude == 0.0) {
            0.0
        } else if (magnitude >= UA_THRESHOLD) {
            value / 1_000_000.0
        } else {
            value / 1_000.0
        }
        return amps.takeIf { it.isFinite() && abs(it) <= maxAbsA }
    }

    /** Convert a power node to watts. Accepts microwatts or milliwatts. */
    fun powerW(raw: String?, maxAbsW: Double = 500.0): Double? {
        val value = number(raw) ?: return null
        val magnitude = abs(value)
        val watts = if (magnitude >= UW_THRESHOLD) value / 1_000_000.0 else value / 1_000.0
        return watts.takeIf { it.isFinite() && abs(it) <= maxAbsW }
    }

    /** Convert a temperature node to degrees Celsius (tenths of °C or millidegrees). */
    fun temperatureC(raw: String?): Double? {
        val value = number(raw) ?: return null
        val celsius = if (abs(value) > 1_000.0) value / 1_000.0 else value / 10.0
        return celsius.takeIf { it.isFinite() && it in -40.0..120.0 }
    }
}

/** Everything useful that could be read from kernel power_supply nodes. All fields optional. */
data class KernelProbe(
    val batteryVoltageV: Double? = null,
    val batteryCurrentA: Double? = null,
    val batteryTempC: Double? = null,
    val batteryLevelPercent: Int? = null,
    val cycleCount: Int? = null,
    val inputVoltageV: Double? = null,
    val inputCurrentA: Double? = null,
    val inputCurrentLimitA: Double? = null,
    val inputPowerLimitW: Double? = null,
    val maxVoltageV: Double? = null,
    val maxCurrentA: Double? = null,
    val usbOnline: Int? = null,
    val ppsFlag: Boolean? = null,
    val pdFlag: Boolean? = null,
    val protocolCandidates: List<ProtocolCandidate> = emptyList(),
    val extraEvidence: List<String> = emptyList(),
)

/**
 * Best-effort probe of `/sys/class/power_supply`.
 *
 * Everything is optional: on most retail Android builds SELinux denies directory listing and
 * node reads to third-party apps, in which case every field is simply null.
 */
class KernelChargerProbe(
    private val reader: SysfsReader = FileSysfsReader(),
    private val basePath: String = "/sys/class/power_supply",
) {
    private data class Supply(val name: String, val dir: String, val type: String?)

    private data class UsbNodes(
        val supply: Supply,
        val online: String?,
        val usbType: String?,
        val realType: String?,
        val chargerType: String?,
        val typeRaw: String?,
        val pdActive: String?,
        val ppsActive: String?,
        val ppsEnable: String?,
        val voltageNow: String?,
        val currentNow: String?,
        val voltageMax: String?,
        val currentMax: String?,
        val inputCurrentLimit: String?,
        val inputPowerLimit: String?,
    )

    fun probe(): KernelProbe {
        val supplies = discoverSupplies()
        val batterySupply = pickBatterySupply(supplies)
        val batteryDir = batterySupply?.dir ?: "$basePath/battery"

        val batteryVoltage = SysfsParse.voltageV(read(batteryDir, "voltage_now"), minV = 2.0, maxV = 15.0)
        val batteryCurrent = SysfsParse.currentA(read(batteryDir, "current_now"), maxAbsA = 30.0)
        val batteryTemp = SysfsParse.temperatureC(read(batteryDir, "temp"))
        val batteryLevel = SysfsParse.int(read(batteryDir, "capacity"))?.takeIf { it in 0..100 }
        val batteryCycleCount = SysfsParse.int(read(batteryDir, "cycle_count"))?.takeIf { it in 0..1_000_000 }

        val usb = pickUsbNodes(supplies)
        val usbOnline = usb?.let { SysfsParse.int(it.online) }
        val offline = usbOnline == 0

        val inputVoltage = if (offline) null else usb?.let {
            SysfsParse.voltageV(it.voltageNow, minV = 0.5, maxV = 60.0)?.takeIf { v -> v > 0.0 }
        }
        val inputCurrent = if (offline) null else usb?.let {
            SysfsParse.currentA(it.currentNow, maxAbsA = 30.0)?.let(::abs)?.takeIf { a -> a > 0.0001 }
        }
        val inputCurrentLimit = usb?.let {
            SysfsParse.currentA(it.inputCurrentLimit, maxAbsA = 30.0)?.let(::abs)?.takeIf { a -> a > 0.0001 }
        }
        val inputPowerLimit = usb?.let {
            SysfsParse.powerW(it.inputPowerLimit, maxAbsW = 300.0)?.takeIf { w -> w > 0.0 }
        }
        val voltageMax = usb?.let {
            SysfsParse.voltageV(it.voltageMax, minV = 0.5, maxV = 60.0)?.takeIf { v -> v > 0.0 }
        }
        val currentMax = usb?.let {
            SysfsParse.currentA(it.currentMax, maxAbsA = 30.0)?.let(::abs)?.takeIf { a -> a > 0.0001 }
        }

        // Flags: prefer the USB supply, fall back to the battery supply if an OEM put them there.
        val pdSource = firstPresent(
            usb?.pdActive?.let { "usb/pd_active" to it },
            read(batteryDir, "pd_active")?.let { "battery/pd_active" to it },
        )
        val ppsActiveSource = firstPresent(
            usb?.ppsActive?.let { "usb/pps_active" to it },
            read(batteryDir, "pps_active")?.let { "battery/pps_active" to it },
        )
        val ppsEnableSource = firstPresent(
            usb?.ppsEnable?.let { "usb/pps_enable" to it },
            read(batteryDir, "pps_enable")?.let { "battery/pps_enable" to it },
        )
        val pdFlag = pdSource?.let { SysfsParse.bool(it.second) }
        val ppsFlag = ppsActiveSource?.let { SysfsParse.bool(it.second) }
            ?: ppsEnableSource?.let { SysfsParse.bool(it.second) }

        // Protocol candidates in descending order of trustworthiness.
        val candidates = buildList {
            fun add(attribute: String, value: String?, origin: String) {
                if (!value.isNullOrBlank()) add(ProtocolCandidate(attribute, value, origin))
            }
            if (usb != null) {
                add("usb_type", usb.usbType, "usb/usb_type")
                add("real_type", usb.realType, "usb/real_type")
                add("charger_type", usb.chargerType, "usb/charger_type")
                add("type", usb.typeRaw, "usb/type")
            }
            add("usb_type", read(batteryDir, "usb_type"), "battery/usb_type")
            add("real_type", read(batteryDir, "real_type"), "battery/real_type")
            add("charger_type", read(batteryDir, "charger_type"), "battery/charger_type")
        }

        val extraEvidence = buildList {
            if (usb != null && usb.online != null) add("usb/online = ${usb.online}")
            if (usbOnline == 2) add("usb/online = 2 means a programmable supply (PPS)")
            pdSource?.let { add("${it.first} = ${it.second}") }
            ppsActiveSource?.let { add("${it.first} = ${it.second}") }
            ppsEnableSource?.let { add("${it.first} = ${it.second}") }
        }

        return KernelProbe(
            batteryVoltageV = batteryVoltage,
            batteryCurrentA = batteryCurrent,
            batteryTempC = batteryTemp,
            batteryLevelPercent = batteryLevel,
            cycleCount = batteryCycleCount,
            inputVoltageV = inputVoltage,
            inputCurrentA = inputCurrent,
            inputCurrentLimitA = inputCurrentLimit,
            inputPowerLimitW = inputPowerLimit,
            maxVoltageV = voltageMax,
            maxCurrentA = currentMax,
            usbOnline = usbOnline,
            ppsFlag = ppsFlag,
            pdFlag = pdFlag,
            protocolCandidates = candidates,
            extraEvidence = extraEvidence,
        )
    }

    private fun discoverSupplies(): List<Supply> {
        val listed = reader.list(basePath).orEmpty()
            .filter { it.isNotBlank() && !it.startsWith(".") && '/' !in it }
            .distinct()
            .take(24)
        val names = (listed + FALLBACK_SUPPLY_NAMES).distinct()
        return names.map { name ->
            val dir = "$basePath/$name"
            Supply(name, dir, reader.read("$dir/type")?.trim())
        }
    }

    private fun pickBatterySupply(supplies: List<Supply>): Supply? {
        // A supply with an explicit Battery type wins; prefer the conventional "battery" name.
        val convention = supplies.firstOrNull {
            it.type.equals("Battery", ignoreCase = true) && it.name.equals("battery", ignoreCase = true)
        }
        if (convention != null) return convention

        // Some kernels deny reading `type`; fall back to well-known directory names.
        return supplies.firstOrNull { it.type.equals("Battery", ignoreCase = true) }
            ?: supplies.firstOrNull { it.name.lowercase() in BATTERY_NAMES }
    }

    private fun pickUsbNodes(supplies: List<Supply>): UsbNodes? {
        val usbish = supplies.filter { supply ->
            val lower = supply.name.lowercase()
            val type = supply.type.orEmpty().uppercase()
            "usb" in lower || "USB" in type
        }
        val pool = usbish.ifEmpty {
            supplies.filter { it.name.lowercase() in FALLBACK_INPUT_NAMES }
        }
        val nodes = pool.map { readUsbNodes(it) }
        return nodes.maxByOrNull { score(it) }?.takeIf { score(it) > 0 }
    }

    private fun score(nodes: UsbNodes): Int {
        val lower = nodes.supply.name.lowercase()
        val type = nodes.supply.type.orEmpty().uppercase()
        var score = 0
        if (lower == "usb") score += 12
        else if ("usb" in lower) score += 8
        if ("USB" in type) score += 5
        if (nodes.usbType != null) score += 3
        if (nodes.realType != null) score += 2
        if (nodes.voltageNow != null) score += 1
        if (nodes.currentNow != null) score += 1
        if (nodes.online != null) score += 1
        return score
    }

    private fun readUsbNodes(supply: Supply): UsbNodes = UsbNodes(
        supply = supply,
        online = read(supply.dir, "online"),
        usbType = read(supply.dir, "usb_type"),
        realType = read(supply.dir, "real_type"),
        chargerType = read(supply.dir, "charger_type"),
        typeRaw = supply.type?.takeIf { it.isNotBlank() && !it.equals("USB", ignoreCase = true) },
        pdActive = read(supply.dir, "pd_active"),
        ppsActive = read(supply.dir, "pps_active"),
        ppsEnable = read(supply.dir, "pps_enable"),
        voltageNow = read(supply.dir, "voltage_now"),
        currentNow = read(supply.dir, "current_now"),
        voltageMax = read(supply.dir, "voltage_max"),
        currentMax = read(supply.dir, "current_max"),
        inputCurrentLimit = read(supply.dir, "input_current_limit"),
        inputPowerLimit = read(supply.dir, "input_power_limit"),
    )

    private fun read(dir: String, attribute: String): String? = reader.read("$dir/$attribute")

    private fun firstPresent(vararg values: Pair<String, String>?): Pair<String, String>? =
        values.firstOrNull { it != null }

    private companion object {
        val FALLBACK_SUPPLY_NAMES = listOf(
            "battery", "usb", "usb_port", "pc_port", "charger", "main", "ac", "wireless",
            "qcom-battmgr-bat", "qcom-battmgr-usb", "bms",
        )
        val BATTERY_NAMES = setOf("battery", "batt", "bms", "qcom-battmgr-bat")
        val FALLBACK_INPUT_NAMES = setOf("charger", "main", "pc_port", "ac", "dc", "usb_port")
    }
}
