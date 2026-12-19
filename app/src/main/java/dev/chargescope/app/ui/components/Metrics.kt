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
import androidx.compose.foundation.layout.Arrangement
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
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import dev.chargescope.app.util.DASH

/** Everything needed to draw one number tile. */
data class MetricUi(
    val label: String,
    val value: String,
    val unit: String = "",
    val caption: String,
    val valueColor: Color = TextPrimary,
)

@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title.uppercase(),
        modifier = modifier.padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = TextSecondary,
    )
}

/** A section of number tiles laid out in two columns. */
@Composable
fun MetricSection(
    title: String,
    metrics: List<MetricUi>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionTitle(title)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in metrics.chunked(2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MetricTile(metric = row[0], modifier = Modifier.weight(1f))
                    if (row.size > 1) {
                        MetricTile(metric = row[1], modifier = Modifier.weight(1f))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun MetricTile(
    metric: MetricUi,
    modifier: Modifier = Modifier,
) {
    // Long text values ("Not charging", "Over voltage") shrink a little so they never wrap.
    val valueFontSize = when {
        metric.value.length >= 10 -> 19.sp
        metric.value.length >= 8 -> 22.sp
        else -> 27.sp
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Panel,
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.75f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp)) {
            Text(
                text = metric.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(9.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = metric.value,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = valueFontSize,
                        lineHeight = (valueFontSize.value * 1.16f).sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = metric.valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metric.unit.isNotEmpty() && metric.value != DASH) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = metric.unit,
                        modifier = Modifier.padding(bottom = 3.dp),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = metric.caption,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
