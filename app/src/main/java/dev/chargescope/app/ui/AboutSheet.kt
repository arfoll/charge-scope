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

package dev.chargescope.app.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.data.PrivilegedState
import dev.chargescope.app.data.PrivilegedStatus
import dev.chargescope.app.data.ProtocolEstimate
import dev.chargescope.app.privileged.ShizukuKernelBridge
import dev.chargescope.app.ui.theme.AlertCoral
import dev.chargescope.app.ui.theme.ChargeGreen
import dev.chargescope.app.ui.theme.ElectricCyan
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Ink
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.PanelRaised
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.ui.theme.WarmAmber
import java.util.Locale

private const val DEVELOPER_GITHUB = "https://github.com/arfoll"
private const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/**
 * About & settings sheet: polarity correction for ROMs with inverted current sign, transparency
 * about direct readings vs estimates, raw USB/protocol evidence, and credit/license information.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(
    snapshot: ChargeSnapshot?,
    invertPolarity: Boolean,
    onInvertPolarityChange: (Boolean) -> Unit,
    privilegedStatus: PrivilegedStatus,
    onRequestPrivilegedAccess: () -> Unit,
    onRefreshPrivileged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Panel,
        contentColor = TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = Hairline,
                    shape = RoundedCornerShape(50),
                ) {
                    Spacer(Modifier.width(36.dp).height(4.dp))
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "About Charge Scope",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "What the app can measure, what it guesses (and says so), and who made it.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )

            Spacer(Modifier.height(18.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = PanelRaised,
                border = BorderStroke(1.dp, Hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Invert current polarity",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Turn on if charging shows negative current or discharging shows positive. " +
                                "Some ROMs reverse Android's documented sign convention. This also flips stored history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = invertPolarity,
                        onCheckedChange = onInvertPolarityChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ink,
                            checkedTrackColor = ChargeGreen,
                            checkedBorderColor = ChargeGreen,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Panel,
                            uncheckedBorderColor = Hairline,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            PrivilegedDetectionSection(
                status = privilegedStatus,
                onRequestAccess = onRequestPrivilegedAccess,
                onRefresh = onRefreshPrivileged,
                onOpenManager = {
                    openShizukuManager(context) {
                        uriHandler.openUri(ShizukuKernelBridge.SHIZUKU_DOWNLOAD_URL)
                    }
                },
                onGetShizuku = { uriHandler.openUri(ShizukuKernelBridge.SHIZUKU_DOWNLOAD_URL) },
            )

            Spacer(Modifier.height(22.dp))

            ProtocolEvidenceSection(snapshot = snapshot)

            Spacer(Modifier.height(22.dp))

            UsbEvidenceSection(snapshot = snapshot)

            Spacer(Modifier.height(22.dp))

            Text(
                text = "WHERE THE NUMBERS COME FROM",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                InfoBullet(
                    "Battery power is net power at the cell: battery voltage × current entering the cell. " +
                        "It is not the power drawn from the wall; charger conversion losses are not included.",
                )
                InfoBullet(
                    "Voltage, current, level, temperature, status, health and cycle count come from Android's " +
                        "BatteryManager. Charger voltage, input current and protocol nodes come from the kernel " +
                        "and are shown when readable, either directly or through the optional Shizuku helper.",
                )
                InfoBullet(
                    "PPS, Quick Charge and USB PD have no public Android API. When kernel nodes such as usb_type, " +
                        "real_type, online, pps_active or pd_active are readable (directly or via Shizuku), the " +
                        "card shows direct readings (Active / Not active). When they are not, the card shows an " +
                        "amber EST. guess based on battery power, charger limits and USB data state; guesses are " +
                        "always marked and never mixed with direct readings.",
                )
                InfoBullet(
                    "USB data mode, active functions and whether a host such as a PC is attached come from Android's " +
                        "sticky USB state broadcast (MTP, PTP, ADB, tethering, webcam, MIDI, ...). Link speed and " +
                        "USB generation come from kernel UDC / Type-C nodes or the hidden UsbManager bandwidth API " +
                        "inside the optional Shizuku helper when available. There is no public API for link speed, " +
                        "so it is reported as unavailable rather than guessed.",
                )
                InfoBullet(
                    "History records one sample every two seconds while the app is on screen, keeps the most " +
                        "recent hour in private app storage, and is never uploaded. The app has no INTERNET " +
                        "permission and asks for no runtime permissions; optional Shizuku access is brokered by " +
                        "the Shizuku app.",
                )
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = "ABOUT THE DEVELOPER",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = PanelRaised,
                border = BorderStroke(1.dp, Hairline),
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Text(
                        text = "Brendan Le Foll",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Charge Scope was designed, built and is maintained by Brendan Le Foll.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    LinkRow(
                        text = "GitHub · @arfoll",
                        url = DEVELOPER_GITHUB,
                        color = ElectricCyan,
                        onOpen = { uriHandler.openUri(DEVELOPER_GITHUB) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Version 1.0.0 · Free software under GPL-3.0-or-later",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinkRow(
                        text = "Read the GNU GPL v3 license",
                        url = GPL_URL,
                        color = TextSecondary,
                        onOpen = { uriHandler.openUri(GPL_URL) },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "Device: ${deviceLabel()}",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ChargeGreen,
                    contentColor = Ink,
                ),
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun PrivilegedDetectionSection(
    status: PrivilegedStatus,
    onRequestAccess: () -> Unit,
    onRefresh: () -> Unit,
    onOpenManager: () -> Unit,
    onGetShizuku: () -> Unit,
) {
    val active = status.isActive
    val chipText = when (status.state) {
        PrivilegedState.CHECKING -> "CHECKING"
        PrivilegedState.SHIZUKU_NOT_INSTALLED -> "NOT INSTALLED"
        PrivilegedState.SHIZUKU_NOT_RUNNING -> "NOT RUNNING"
        PrivilegedState.PERMISSION_NEEDED, PrivilegedState.PERMISSION_DENIED -> "PERMISSION"
        PrivilegedState.STARTING -> "STARTING"
        PrivilegedState.ACTIVE_SHELL, PrivilegedState.ACTIVE_ROOT -> "ACTIVE"
        PrivilegedState.ERROR -> "ERROR"
        PrivilegedState.UNAVAILABLE -> "UNAVAILABLE"
    }
    val chipColor = when {
        active -> ChargeGreen
        status.state == PrivilegedState.ERROR || status.state == PrivilegedState.UNAVAILABLE -> AlertCoral
        status.state == PrivilegedState.SHIZUKU_NOT_INSTALLED ||
            status.state == PrivilegedState.SHIZUKU_NOT_RUNNING -> TextTertiary
        else -> WarmAmber
    }

    Text(
        text = "REAL DETECTION VIA SHIZUKU (OPTIONAL)",
        style = MaterialTheme.typography.labelMedium,
        color = TextSecondary,
    )
    Spacer(Modifier.height(8.dp))

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = PanelRaised,
        border = BorderStroke(
            1.dp,
            if (active) ChargeGreen.copy(alpha = 0.28f) else Hairline,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Privileged kernel reads",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.width(8.dp))
                val chipShape = RoundedCornerShape(50)
                Text(
                    text = chipText,
                    modifier = Modifier
                        .background(chipColor.copy(alpha = 0.12f), chipShape)
                        .border(1.dp, chipColor.copy(alpha = 0.28f), chipShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                    color = chipColor,
                    maxLines = 1,
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Android normally blocks charger and USB kernel nodes from apps. With Shizuku " +
                    "(or Sui with Magisk) running as ADB shell or root, Charge Scope can read power_supply " +
                    "nodes through a privileged helper: real PPS, Quick Charge and USB PD states, plus " +
                    "charger VBUS, input current, input power and, where allowed, USB link speed. It’s " +
                    "optional — without it the app still works and labels its guesses.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )

            if (status.message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) ChargeGreen else TextSecondary,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (status.state) {
                    PrivilegedState.SHIZUKU_NOT_INSTALLED -> {
                        PrimarySheetAction(text = "Get Shizuku", onClick = onGetShizuku, modifier = Modifier.weight(1f))
                        SecondarySheetAction(text = "Re-check", onClick = onRefresh, modifier = Modifier.weight(1f))
                    }
                    PrivilegedState.SHIZUKU_NOT_RUNNING -> {
                        PrimarySheetAction(text = "Open Shizuku", onClick = onOpenManager, modifier = Modifier.weight(1f))
                        SecondarySheetAction(text = "Re-check", onClick = onRefresh, modifier = Modifier.weight(1f))
                    }
                    PrivilegedState.PERMISSION_NEEDED, PrivilegedState.PERMISSION_DENIED -> {
                        PrimarySheetAction(text = "Grant access", onClick = onRequestAccess, modifier = Modifier.weight(1f))
                        SecondarySheetAction(text = "Open Shizuku", onClick = onOpenManager, modifier = Modifier.weight(1f))
                    }
                    PrivilegedState.ERROR, PrivilegedState.UNAVAILABLE -> {
                        PrimarySheetAction(text = "Re-check", onClick = onRefresh, modifier = Modifier.weight(1f))
                        SecondarySheetAction(text = "Open Shizuku", onClick = onOpenManager, modifier = Modifier.weight(1f))
                    }
                    PrivilegedState.CHECKING, PrivilegedState.STARTING,
                    PrivilegedState.ACTIVE_SHELL, PrivilegedState.ACTIVE_ROOT -> {
                        SecondarySheetAction(text = "Re-check Shizuku", onClick = onRefresh, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimarySheetAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = ChargeGreen, contentColor = Ink),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun SecondarySheetAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        border = BorderStroke(1.dp, Hairline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

private fun openShizukuManager(context: Context, fallback: () -> Unit) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(
        ShizukuKernelBridge.SHIZUKU_MANAGER_PACKAGE,
    )
    if (launchIntent == null) {
        fallback()
        return
    }
    try {
        context.startActivity(launchIntent)
    } catch (_: Throwable) {
        fallback()
    }
}

@Composable
private fun ProtocolEvidenceSection(snapshot: ChargeSnapshot?) {
    val protocol = snapshot?.protocol
    val wired = snapshot?.power?.hasWired == true
    val evidence = protocol?.evidence.orEmpty()
    val estimate = if (wired) protocol?.estimate else null

    Text(
        text = "CHARGER PROTOCOL EVIDENCE",
        style = MaterialTheme.typography.labelMedium,
        color = TextSecondary,
    )
    Spacer(Modifier.height(8.dp))

    if (evidence.isNotEmpty()) {
        protocol?.summary?.let { summary ->
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
        }
        EvidenceList(evidence)
    }

    if (estimate != null) {
        if (evidence.isNotEmpty()) Spacer(Modifier.height(12.dp))
        EstimateCard(estimate = estimate)
    } else if (evidence.isEmpty()) {
        Text(
            text = if (snapshot != null && wired) {
                "No charger protocol nodes were readable from the app process. Enable Shizuku above for real " +
                    "kernel reads on this device, or rely on the clearly labelled estimate."
            } else {
                "No charger protocol evidence to show right now. Connect a USB charger: direct kernel nodes are " +
                    "used where readable (directly or via Shizuku), and an explicitly labelled estimate is shown " +
                    "where they are not."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
}

@Composable
private fun EstimateCard(estimate: ProtocolEstimate) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = WarmAmber.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.28f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = "ESTIMATED, NOT READ",
                style = MaterialTheme.typography.labelSmall,
                color = WarmAmber,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${estimate.headline}  ·  PPS ${estimate.pps.label}  ·  Quick Charge ${estimate.qc.label}  ·  USB PD ${estimate.pd.label}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = estimate.summary,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "This is a guess calculated from the readings, not a kernel protocol value.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun UsbEvidenceSection(snapshot: ChargeSnapshot?) {
    val evidence = snapshot?.usbData?.evidence.orEmpty()

    Text(
        text = "USB DATA EVIDENCE",
        style = MaterialTheme.typography.labelMedium,
        color = TextSecondary,
    )
    Spacer(Modifier.height(8.dp))

    if (evidence.isEmpty()) {
        Text(
            text = "No USB data state was readable. Android's USB state broadcast and kernel UDC / Type-C " +
                "speed nodes were unavailable.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    } else {
        EvidenceList(evidence)
    }
}

@Composable
private fun EvidenceList(lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in lines) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = PanelRaised,
            ) {
                Text(
                    text = line,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    ),
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun LinkRow(
    text: String,
    url: String,
    color: androidx.compose.ui.graphics.Color,
    onOpen: () -> Unit,
) {
    Text(
        text = "$text  ↗",
        modifier = Modifier
            .clickable(onClickLabel = "Open $url", onClick = onOpen)
            .padding(vertical = 3.dp),
        style = MaterialTheme.typography.labelLarge,
        color = color,
    )
}

@Composable
private fun InfoBullet(text: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "•",
            modifier = Modifier.width(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = ChargeGreen,
        )
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
    }
}

private fun deviceLabel(): String {
    val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { char ->
        if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString()
    }
    val model = Build.MODEL.orEmpty()
    val name = when {
        manufacturer.isBlank() -> model
        model.startsWith(manufacturer, ignoreCase = true) -> model
        else -> "$manufacturer $model"
    }
    return "$name · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
}
