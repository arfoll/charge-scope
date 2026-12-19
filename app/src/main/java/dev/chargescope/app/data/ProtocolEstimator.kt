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
import kotlin.math.abs

/**
 * Heuristic protocol guess used only when kernel protocol nodes are unreadable.
 *
 * Android exposes no public API for PPS, Quick Charge or USB PD. Rather than leaving the card
 * empty, this estimator looks at the numbers that are available:
 *  - net battery power (and VBUS / input power when the kernel happens to expose them),
 *  - the voltage / current limit Android reports for the charger, and
 *  - whether the USB port has an active data host (PC-style port).
 *
 * The result is always rendered with an explicit "Est." marker and Likely / Possible / Unlikely
 * labels. It is never mixed into the directly-read protocol fields in [ProtocolInfo].
 */
object ProtocolEstimator {
    private const val HIGH_VOLTAGE_MIN_V = 5.5
    private const val BASIC_POWER_MAX_W = 10.0
    private const val FAST_POWER_MIN_W = 18.0
    private const val FIVE_VOLT_HIGH_POWER_W = 18.0
    private val FIXED_RAILS_V = doubleArrayOf(9.0, 12.0, 15.0, 20.0, 28.0, 36.0, 48.0)

    /**
     * @param hasDataHost true when the port is acting as a USB data link to a host (for example
     *   a PC), which makes fixed-voltage USB PD much more likely than PPS or Quick Charge.
     * @return null when the phone is not on a wired charger. A non-null "Unclear" estimate is
     *   returned for a wired charger when there is not enough data for a useful guess.
     */
    fun estimate(
        power: PowerConnection,
        status: ChargeStatus,
        batteryPowerW: Double?,
        inputVoltageV: Double?,
        inputPowerW: Double?,
        chargerMaxVoltageV: Double?,
        chargerMaxCurrentA: Double?,
        hasDataHost: Boolean,
    ): ProtocolEstimate? {
        if (!power.hasWired) return null

        // Only trust measured power while the battery is actually charging. At "full" the taper
        // makes power tiny even on a very fast charger, so limits are the only useful hint there.
        val measuredPowerW = if (status == ChargeStatus.CHARGING || status == ChargeStatus.UNKNOWN) {
            listOfNotNull(
                batteryPowerW?.takeIf { it.isFinite() && it > 0.0 },
                inputPowerW?.takeIf { it.isFinite() && it > 0.0 },
            ).maxOrNull()
        } else {
            null
        }
        val maxV = chargerMaxVoltageV?.takeIf { it.isFinite() && it > 0.0 }
        val maxI = chargerMaxCurrentA?.takeIf { it.isFinite() && it > 0.0 }
        val maxP = if (maxV != null && maxI != null) maxV * maxI else null
        val vbus = inputVoltageV?.takeIf { it.isFinite() && it > 0.0 }

        // ---- High-voltage evidence: an observed rail wins over a reported limit. -------------
        val observedHighVoltage = vbus != null && vbus > HIGH_VOLTAGE_MIN_V
        val limitHighVoltage = maxV != null && maxV > HIGH_VOLTAGE_MIN_V
        val highVoltage = when {
            observedHighVoltage -> vbus
            limitHighVoltage -> maxV
            else -> null
        }
        if (highVoltage != null) {
            val rail = "~" + volts(highVoltage)
            val source = if (observedHighVoltage) "observed VBUS" else "reported limit"
            return when {
                // A voltage that is not one of the standard fixed PD/QC rails is most likely PPS.
                !isFixedRail(highVoltage) -> ProtocolEstimate(
                    headline = "PPS / USB PD",
                    pps = EstimateLevel.LIKELY,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.LIKELY,
                    summary = "A non-standard high voltage ($rail, $source) suggests a programmable PPS " +
                        "contract over USB PD; Quick Charge is also possible.",
                )

                // On a port with an active data host, fixed high-voltage PD is the norm.
                hasDataHost -> ProtocolEstimate(
                    headline = "USB PD",
                    pps = EstimateLevel.UNLIKELY,
                    qc = EstimateLevel.UNLIKELY,
                    pd = EstimateLevel.LIKELY,
                    summary = "A fixed high-voltage rail ($rail, $source) with an active USB data host points " +
                        "to fixed-voltage USB PD rather than PPS or Quick Charge.",
                )

                // More than 3.25 A at a high voltage implies a >3 A or PPS contract.
                maxI != null && maxI > 3.25 -> ProtocolEstimate(
                    headline = "PPS / USB PD",
                    pps = EstimateLevel.LIKELY,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.LIKELY,
                    summary = "High voltage ($rail) with a reported current limit above 3.25 A suggests USB PD " +
                        "with a PPS or high-current profile.",
                )

                else -> ProtocolEstimate(
                    headline = "USB PD",
                    pps = EstimateLevel.POSSIBLE,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.LIKELY,
                    summary = "A fixed high-voltage rail ($rail, $source) is typical of USB PD; PPS and Quick " +
                        "Charge stay possible without kernel protocol data.",
                )
            }
        }

        // ---- No high-voltage evidence: classify by actual power and the reported limit. ------
        val maxVIsFive = maxV != null && maxV <= HIGH_VOLTAGE_MIN_V
        val limitText = limitDescription(maxV, maxI)

        if (measuredPowerW == null) {
            return when {
                maxVIsFive && maxP != null && maxP > FIVE_VOLT_HIGH_POWER_W -> ProtocolEstimate(
                    headline = "USB PD / PPS",
                    pps = EstimateLevel.LIKELY,
                    qc = EstimateLevel.UNLIKELY,
                    pd = EstimateLevel.LIKELY,
                    summary = "A $limitText limit with no high-voltage draw suggests a 5 A USB PD or PPS " +
                        "contract at 5 V; Quick Charge normally raises voltage.",
                )

                status == ChargeStatus.FULL && maxVIsFive -> ProtocolEstimate(
                    headline = "Unclear",
                    pps = EstimateLevel.POSSIBLE,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.POSSIBLE,
                    summary = "Battery is full, so power draw cannot reveal the fast-charge mode; the reported " +
                        "limit ($limitText) is 5 V-class.",
                )

                maxVIsFive -> ProtocolEstimate(
                    headline = "Standard 5 V",
                    pps = EstimateLevel.UNLIKELY,
                    qc = EstimateLevel.UNLIKELY,
                    pd = EstimateLevel.UNLIKELY,
                    summary = "No high-voltage rail or high-power draw is reported" +
                        (if (limitText != null) " ($limitText limit)" else "") +
                        ", so PPS, Quick Charge and USB PD look unlikely.",
                )

                else -> ProtocolEstimate(
                    headline = "Unclear",
                    pps = EstimateLevel.POSSIBLE,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.POSSIBLE,
                    summary = "Not enough data yet: no charging power or charger voltage limit was reported.",
                )
            }
        }

        // Basic 5 V-class charging, typical of SDP data ports and simple chargers.
        if (measuredPowerW < BASIC_POWER_MAX_W) {
            val context = when {
                hasDataHost && limitText != null -> "an active USB data host and a $limitText limit"
                hasDataHost -> "an active USB data host"
                limitText != null -> "a $limitText limit"
                else -> null
            }
            return ProtocolEstimate(
                headline = "Standard 5 V",
                pps = EstimateLevel.UNLIKELY,
                qc = EstimateLevel.UNLIKELY,
                pd = EstimateLevel.UNLIKELY,
                summary = if (context != null) {
                    "${watts(measuredPowerW)} with $context looks like basic 5 V charging, so PPS, Quick Charge " +
                        "and USB PD look unlikely."
                } else {
                    "${watts(measuredPowerW)} looks like basic 5 V charging, so PPS, Quick Charge and USB PD " +
                        "look unlikely."
                },
            )
        }

        // 10-18 W without high-voltage evidence: either high-current 5 V or an unclear fast mode.
        if (measuredPowerW < FAST_POWER_MIN_W) {
            return if (maxVIsFive) {
                ProtocolEstimate(
                    headline = "5 V high current",
                    pps = EstimateLevel.POSSIBLE,
                    qc = EstimateLevel.UNLIKELY,
                    pd = EstimateLevel.POSSIBLE,
                    summary = "${watts(measuredPowerW)} at a reported 5 V limit looks like a 3 A-class 5 V supply. " +
                        "PPS or USB PD at 5 V is possible; Quick Charge is unlikely because it normally raises voltage.",
                )
            } else {
                ProtocolEstimate(
                    headline = "Fast charging",
                    pps = EstimateLevel.POSSIBLE,
                    qc = EstimateLevel.POSSIBLE,
                    pd = EstimateLevel.POSSIBLE,
                    summary = "${watts(measuredPowerW)} is above basic 5 V charging, but PPS, Quick Charge and USB PD " +
                        "cannot be separated without kernel protocol data or a voltage hint.",
                )
            }
        }

        // 18 W or more without a high-voltage hint.
        if (maxVIsFive) {
            return ProtocolEstimate(
                headline = "USB PD / PPS",
                pps = EstimateLevel.LIKELY,
                qc = EstimateLevel.UNLIKELY,
                pd = EstimateLevel.LIKELY,
                summary = "${watts(measuredPowerW)} with a reported 5 V limit exceeds plain 3 A charging, " +
                    "suggesting a 5 A USB PD or PPS contract; Quick Charge normally raises voltage.",
            )
        }
        return ProtocolEstimate(
            headline = "USB PD",
            pps = EstimateLevel.POSSIBLE,
            qc = EstimateLevel.POSSIBLE,
            pd = EstimateLevel.LIKELY,
            summary = "${watts(measuredPowerW)} is fast-charge territory. USB PD is the most common mode at this " +
                "power, but PPS and Quick Charge are possible without kernel protocol data.",
        )
    }

    private fun isFixedRail(voltage: Double): Boolean =
        FIXED_RAILS_V.any { rail -> abs(voltage - rail) <= 0.45 }

    private fun limitDescription(maxV: Double?, maxI: Double?): String? {
        if (maxV == null) return null
        if (maxI == null) return volts(maxV)
        return "${volts(maxV)} × ${amps(maxI)}"
    }

    private fun volts(value: Double): String = String.format(Locale.US, "%.1f V", value)

    private fun amps(value: Double): String = String.format(Locale.US, "%.1f A", value)

    private fun watts(value: Double): String = String.format(Locale.US, "%.1f W", value)
}
