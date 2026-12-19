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

package dev.chargescope.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chargescope.app.data.UsbDataInfo
import dev.chargescope.app.data.UsbDataRole
import dev.chargescope.app.ui.theme.ElectricCyan
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.util.present

/**
 * Data-side USB card: shows when the phone has an active data link to a host such as a PC, which
 * USB functions/modes are enabled, and (when readable) the negotiated link speed and data role.
 */
@Composable
fun UsbDataCard(
    usbData: UsbDataInfo,
    modifier: Modifier = Modifier,
) {
    val presentation = usbData.present()
    val chipColor = if (presentation.chipActive) ElectricCyan else TextTertiary
    val chipShape = RoundedCornerShape(50)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "USB DATA",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = presentation.chip,
                    modifier = Modifier
                        .background(
                            if (presentation.chipActive) ElectricCyan.copy(alpha = 0.12f) else Panel.copy(alpha = 0f),
                            chipShape,
                        )
                        .border(
                            1.dp,
                            if (presentation.chipActive) ElectricCyan.copy(alpha = 0.28f) else Hairline,
                            chipShape,
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.5.sp),
                    color = chipColor,
                    maxLines = 1,
                )
            }

            Spacer(Modifier.height(13.dp))

            Text(
                text = presentation.headline,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (presentation.chipActive) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = presentation.detail,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )

            Spacer(Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                UsbDataFact(
                    label = "Link speed",
                    value = presentation.speedValue,
                    caption = presentation.speedCaption,
                    valueColor = if (usbData.linkSpeed != null) TextPrimary else TextSecondary,
                    modifier = Modifier.weight(1.15f),
                )
                Spacer(Modifier.width(14.dp))
                UsbDataFact(
                    label = "Data role",
                    value = presentation.roleValue,
                    caption = presentation.roleCaption,
                    valueColor = if (usbData.role != UsbDataRole.UNKNOWN) TextPrimary else TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun UsbDataFact(
    label: String,
    value: String,
    caption: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val valueFontSize = when {
        value.length >= 14 -> 17.sp
        value.length >= 10 -> 19.sp
        else -> 22.sp
    }
    Column(modifier = modifier) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = TextTertiary,
            maxLines = 1,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = valueFontSize,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = TextTertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
