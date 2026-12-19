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

import java.util.Locale

enum class ProtocolState {
    ACTIVE,
    INACTIVE,
    UNKNOWN,
}

enum class NegotiatedProtocol(val defaultLabel: String) {
    PPS("USB PD PPS"),
    PD_AVS("USB PD AVS"),
    PD("USB PD"),
    QC_3_PLUS("Quick Charge 3+"),
    QC_3("Quick Charge 3.0"),
    QC("Quick Charge"),
    PROPRIETARY("Proprietary fast charge"),
    DCP("BC 1.2 DCP"),
    CDP("BC 1.2 CDP"),
    SDP("USB SDP"),
    USB_C("USB Type-C default"),
    USB_FLOAT("USB Float"),
    ACA("USB ACA"),
    APPLE("Apple Brick ID"),
    WIRELESS("Wireless"),
    UNKNOWN("Not reported"),
}

/**
 * A raw protocol-related value read from a kernel power_supply node.
 *
 * @param attribute the attribute name: usb_type, real_type, charger_type or type
 * @param raw the unmodified file contents
 * @param origin a short path used in evidence text, e.g. "usb/usb_type"
 */
data class ProtocolCandidate(
    val attribute: String,
    val raw: String,
    val origin: String,
) {
    constructor(attribute: String, raw: String) : this(attribute, raw, attribute)
}

data class ProtocolSignals(
    /** True when a wired charger (USB or AC) is attached, so USB protocols can be active. */
    val wiredChargingPossible: Boolean,
    val candidates: List<ProtocolCandidate> = emptyList(),
    /** Value of the USB supply's `online` node: 0 offline, 1 fixed, 2 programmable. */
    val usbOnline: Int? = null,
    /** Explicit `pps_active`-style kernel flag, when present. */
    val ppsFlag: Boolean? = null,
    /** Explicit `pd_active`-style kernel flag, when present. */
    val pdFlag: Boolean? = null,
    val extraEvidence: List<String> = emptyList(),
)

/** Likelihood used by the clearly-labelled guess shown when kernel protocol data is unavailable. */
enum class EstimateLevel(val label: String) {
    LIKELY("Likely"),
    POSSIBLE("Possible"),
    UNLIKELY("Unlikely"),
}

/**
 * A heuristic guess of the charging protocol, derived only from measured battery power, charger
 * limits reported by Android, and whether the USB port has an active data host. It is always
 * presented as an estimate ("Est.") and never as a direct protocol reading.
 */
data class ProtocolEstimate(
    /** Short overall guess, e.g. "Standard 5 V", "USB PD", "PPS / USB PD". */
    val headline: String,
    val pps: EstimateLevel,
    val qc: EstimateLevel,
    val pd: EstimateLevel,
    /** Plain-language reasoning shown under the protocol card and in the About sheet. */
    val summary: String,
)

data class ProtocolInfo(
    val negotiated: NegotiatedProtocol = NegotiatedProtocol.UNKNOWN,
    val pps: ProtocolState = ProtocolState.UNKNOWN,
    val pd: ProtocolState = ProtocolState.UNKNOWN,
    val qc: ProtocolState = ProtocolState.UNKNOWN,
    val negotiatedLabel: String = NegotiatedProtocol.UNKNOWN.defaultLabel,
    val rawType: String? = null,
    val rawSource: String? = null,
    /** One-line explanation of the kernel evidence behind the result. */
    val summary: String? = null,
    /** Detailed lines for the "About readings" sheet. */
    val evidence: List<String> = emptyList(),
    val hasProtocolData: Boolean = false,
    /** Present only when the protocol could not be read and was estimated instead. */
    val estimate: ProtocolEstimate? = null,
)

/**
 * Best-effort charger protocol detection from kernel power_supply values.
 *
 * Android publishes no API for PPS, Quick Charge or USB PD negotiation. Where a device's kernel
 * exposes nodes such as usb_type / real_type / online they are read best-effort; everywhere else
 * the state stays UNKNOWN instead of being guessed.
 */
object ProtocolDetector {
    private val bracketRegex = Regex("\\[([^\\]]+)]")

    private val qcModes = setOf(
        NegotiatedProtocol.QC_3_PLUS,
        NegotiatedProtocol.QC_3,
        NegotiatedProtocol.QC,
    )

    private val pdModes = setOf(
        NegotiatedProtocol.PPS,
        NegotiatedProtocol.PD_AVS,
        NegotiatedProtocol.PD,
    )

    /** Extract the active value from a kernel list like "[PD_PPS] SDP DCP CDP". */
    fun selectToken(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        bracketRegex.find(text)?.let { match ->
            return match.groupValues[1].trim()
        }
        return text.split(Regex("\\s+")).firstOrNull().orEmpty().trim()
    }

    /** Classify a raw kernel power_supply / usb_type token. Returns null when it is not specific. */
    fun classify(raw: String): NegotiatedProtocol? {
        val token = selectToken(raw)
        val compact = compact(token)
        if (compact.isEmpty() || compact in IGNORED_TOKENS) return null

        return when {
            // PPS and AVS tokens can include each other: check PPS first, then AVS.
            compact.contains("PPS") -> NegotiatedProtocol.PPS
            compact.contains("AVS") -> NegotiatedProtocol.PD_AVS

            // Qualcomm Quick Charge variants.
            compact.contains("HVDCP3P5") || compact.contains("HVDCP3+") ||
                compact.contains("QC3PLUS") || compact.contains("QC3+") -> NegotiatedProtocol.QC_3_PLUS
            compact.contains("HVDCP3") || compact.contains("QC3") -> NegotiatedProtocol.QC_3
            compact.contains("HVDCP") || compact.contains("QUICKCHARGE") ||
                compact == "QC" || compact.startsWith("QC") -> NegotiatedProtocol.QC

            // Vendor fast-charge protocols that are neither PD nor Quick Charge.
            compact.contains("SUPERVOOC") || compact.contains("VOOC") ||
                compact.contains("WARP") || compact.contains("DASH") ||
                compact.contains("SUPERFLASH") || compact.contains("SUPERDART") ||
                compact.contains("SCP") || compact.contains("FCP") ||
                compact.contains("FLASHCHARGE") || compact.contains("PROPRIETARY") ->
                NegotiatedProtocol.PROPRIETARY

            // USB Power Delivery (fixed voltage or dual-role).
            compact == "PD" || compact.startsWith("PD") || compact.startsWith("USBPD") ||
                compact.contains("POWERDELIVERY") -> NegotiatedProtocol.PD

            // USB Battery Charging 1.2 and Type-C defaults.
            compact.contains("DCP") -> NegotiatedProtocol.DCP
            compact.contains("CDP") -> NegotiatedProtocol.CDP
            compact.contains("SDP") -> NegotiatedProtocol.SDP
            compact.contains("ACA") -> NegotiatedProtocol.ACA
            compact == "USBFLOAT" || compact == "FLOAT" -> NegotiatedProtocol.USB_FLOAT
            compact.contains("BRICK") || compact.contains("APPLE") -> NegotiatedProtocol.APPLE
            compact.contains("WIRELESS") -> NegotiatedProtocol.WIRELESS
            compact == "USBC" || compact == "USBTYPEC" || compact == "C" ||
                compact.startsWith("TYPEC") -> NegotiatedProtocol.USB_C
            // In Qualcomm's `real_type` node, plain "USB" denotes a standard downstream port.
            compact == "USB" -> NegotiatedProtocol.SDP
            else -> null
        }
    }

    fun labelFor(protocol: NegotiatedProtocol, raw: String): String {
        val compact = compact(selectToken(raw))
        return when (protocol) {
            NegotiatedProtocol.PPS ->
                if (compact.contains("AVS")) "USB PD PPS/AVS" else "USB PD PPS"
            NegotiatedProtocol.PD_AVS -> "USB PD AVS"
            NegotiatedProtocol.PD ->
                if (compact.contains("DRP")) "USB PD (dual-role)" else "USB PD"
            NegotiatedProtocol.QC_3_PLUS -> "Quick Charge 3+"
            NegotiatedProtocol.QC_3 -> "Quick Charge 3.0"
            NegotiatedProtocol.QC ->
                if (compact.contains("HVDCP")) "Quick Charge 2.0/3.0" else "Quick Charge"
            NegotiatedProtocol.PROPRIETARY -> when {
                compact.contains("SUPERVOOC") -> "SuperVOOC"
                compact.contains("VOOC") -> "VOOC"
                compact.contains("WARP") -> "Warp Charge"
                compact.contains("DASH") -> "Dash Charge"
                compact.contains("SUPERFLASH") -> "Super Flash"
                compact.contains("SUPERDART") -> "SuperDart"
                compact.contains("SCP") -> "SuperCharge (SCP)"
                compact.contains("FCP") -> "Fast Charge (FCP)"
                compact.contains("FLASHCHARGE") -> "Flash Charge"
                else -> "Proprietary fast charge"
            }
            else -> protocol.defaultLabel
        }
    }

    fun detect(signals: ProtocolSignals): ProtocolInfo {
        val evidence = buildList {
            addAll(signals.extraEvidence)
            for (candidate in signals.candidates) {
                val flattened = candidate.raw.replace(Regex("\\s+"), " ").trim()
                if (flattened.isNotEmpty()) {
                    add("${candidate.origin} = ${flattened.take(96)}")
                }
            }
        }

        if (!signals.wiredChargingPossible) {
            return ProtocolInfo(
                pps = ProtocolState.INACTIVE,
                pd = ProtocolState.INACTIVE,
                qc = ProtocolState.INACTIVE,
                evidence = evidence,
                hasProtocolData = evidence.isNotEmpty(),
            )
        }

        var primary: NegotiatedProtocol? = null
        var primaryToken: String? = null
        var primaryCandidate: ProtocolCandidate? = null

        for (candidate in signals.candidates) {
            val token = selectToken(candidate.raw)
            val protocol = classify(token) ?: continue
            // Some charger drivers statically advertise `type = USB_PD` even when an ordinary
            // DCP/SDP charger is attached. Without a `pd_active` flag that node alone cannot
            // prove a PD contract, so skip generic PD/SDP claims that come only from `type`.
            if (candidate.attribute == "type" &&
                (protocol == NegotiatedProtocol.PD || protocol == NegotiatedProtocol.SDP) &&
                signals.pdFlag != true
            ) {
                continue
            }
            primary = protocol
            primaryToken = token
            primaryCandidate = candidate
            break
        }

        val ppsFromFlag = signals.ppsFlag == true &&
            (primary == null || primary in pdModes)
        // The kernel ABI documents online=2 as "Online Programmable"; its example is a PD_PPS
        // supply. Only use it when the primary node does not name a different protocol.
        val programmableHint = signals.usbOnline == 2 && (primary == null || primary == NegotiatedProtocol.PD)
        val ppsActive = primary == NegotiatedProtocol.PPS || ppsFromFlag || programmableHint
        val pdFromFlag = primary == null && !ppsActive && signals.pdFlag == true
        val hasEvidence = evidence.isNotEmpty()

        // Only indirect hints, or no usable protocol information at all.
        if (primary == null) {
            return when {
                ppsActive -> ProtocolInfo(
                    negotiated = NegotiatedProtocol.PPS,
                    pps = ProtocolState.ACTIVE,
                    pd = ProtocolState.ACTIVE,
                    qc = ProtocolState.UNKNOWN,
                    negotiatedLabel = "USB PD PPS",
                    rawType = if (signals.ppsFlag == true) "pps_active" else "online=2",
                    summary = if (signals.ppsFlag == true) {
                        "Kernel: PPS flag is set, so the supply is operating as USB PD PPS."
                    } else {
                        "Kernel: USB supply is in programmable mode (online = 2), which indicates PPS."
                    },
                    evidence = evidence,
                    hasProtocolData = true,
                )

                pdFromFlag -> ProtocolInfo(
                    negotiated = NegotiatedProtocol.PD,
                    pps = ProtocolState.UNKNOWN,
                    pd = ProtocolState.ACTIVE,
                    qc = ProtocolState.UNKNOWN,
                    negotiatedLabel = "USB PD",
                    rawType = "pd_active",
                    summary = "Kernel: PD active flag is set, so a USB PD contract is in use.",
                    evidence = evidence,
                    hasProtocolData = true,
                )

                else -> ProtocolInfo(
                    pps = ProtocolState.UNKNOWN,
                    pd = ProtocolState.UNKNOWN,
                    qc = ProtocolState.UNKNOWN,
                    summary = if (hasEvidence) {
                        "Kernel nodes are readable, but the active charger protocol was not identified."
                    } else {
                        null
                    },
                    evidence = evidence,
                    hasProtocolData = hasEvidence,
                )
            }
        }

        val effective = if (ppsActive) NegotiatedProtocol.PPS else primary
        val label = when {
            effective == NegotiatedProtocol.PPS && primary != NegotiatedProtocol.PPS ->
                "USB PD PPS"
            else -> labelFor(primary, primaryToken.orEmpty())
        }
        val summary = when {
            primary == NegotiatedProtocol.PPS ->
                "Kernel: ${primaryCandidate?.origin} reports $primaryToken."
            ppsFromFlag ->
                "Kernel: PPS flag is set; ${primaryCandidate?.origin} reports $primaryToken."
            programmableHint ->
                "Kernel: USB supply is in programmable mode (online = 2); " +
                    "${primaryCandidate?.origin} reports $primaryToken."
            else ->
                "Kernel: ${primaryCandidate?.origin} reports $primaryToken."
        }

        return ProtocolInfo(
            negotiated = effective,
            pps = if (ppsActive) ProtocolState.ACTIVE else ProtocolState.INACTIVE,
            pd = if (primary in pdModes || ppsActive) ProtocolState.ACTIVE else ProtocolState.INACTIVE,
            qc = if (primary in qcModes) ProtocolState.ACTIVE else ProtocolState.INACTIVE,
            negotiatedLabel = label,
            rawType = primaryToken,
            rawSource = primaryCandidate?.origin,
            summary = summary,
            evidence = evidence,
            hasProtocolData = true,
        )
    }

    private val IGNORED_TOKENS = setOf(
        "UNKNOWN", "NA", "NONE", "INVALID", "NOTAPPLICABLE", "UNSUPPORTED", "DEFAULT",
    )

    private fun compact(raw: String): String =
        raw.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == '+' }
}
