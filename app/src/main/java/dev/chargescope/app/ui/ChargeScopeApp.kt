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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chargescope.app.ui.theme.ChargeGreen
import dev.chargescope.app.ui.theme.Hairline
import dev.chargescope.app.ui.theme.Ink
import dev.chargescope.app.ui.theme.Panel
import dev.chargescope.app.ui.theme.PanelRaised
import dev.chargescope.app.ui.theme.TextPrimary
import dev.chargescope.app.ui.theme.TextSecondary
import dev.chargescope.app.ui.theme.TextTertiary
import kotlinx.coroutines.launch

/**
 * App shell: header, a two-pane segmented switch ("Live" and "History") backed by a swipeable
 * pager, and the About/settings sheet. Polling runs only while the activity is started.
 */
@Composable
fun ChargeScopeApp(viewModel: ChargeViewModel = viewModel()) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val samples by viewModel.samples.collectAsStateWithLifecycle()
    val invertPolarity by viewModel.invertPolarity.collectAsStateWithLifecycle()
    val privilegedStatus by viewModel.privilegedStatus.collectAsStateWithLifecycle()
    var showAbout by rememberSaveable { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.poll()
        }
    }

    val pagerState = rememberPagerState(pageCount = { PANE_COUNT })
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .fillMaxHeight(),
        ) {
            AppHeader(onOpenAbout = { showAbout = true })
            PaneTabs(
                selectedPage = pagerState.currentPage,
                onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) { page ->
                when (page) {
                    0 -> LiveScreen(
                        snapshot = snapshot,
                        onOpenAbout = { showAbout = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> HistoryScreen(
                        snapshot = snapshot,
                        samples = samples,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (showAbout) {
        AboutSheet(
            snapshot = snapshot,
            invertPolarity = invertPolarity,
            onInvertPolarityChange = viewModel::setInvertPolarity,
            privilegedStatus = privilegedStatus,
            onRequestPrivilegedAccess = viewModel::requestPrivilegedAccess,
            onRefreshPrivileged = viewModel::refreshPrivilegedAccess,
            onDismiss = { showAbout = false },
        )
    }
}

@Composable
private fun AppHeader(onOpenAbout: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 14.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Charge Scope",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = "USB power monitor",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
        IconButton(
            onClick = onOpenAbout,
            modifier = Modifier
                .size(44.dp)
                .background(Panel, CircleShape)
                .border(1.dp, Hairline, CircleShape),
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "About readings and settings",
                tint = TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PaneTabs(
    selectedPage: Int,
    onSelect: (Int) -> Unit,
) {
    val trackShape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp)
            .background(Panel, trackShape)
            .border(1.dp, Hairline, trackShape)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        for (index in 0 until PANE_COUNT) {
            val selected = index == selectedPage
            val itemShape = RoundedCornerShape(50)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(if (selected) PanelRaised else Color.Transparent, itemShape)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(ChargeGreen, CircleShape),
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    text = if (index == 0) "Live" else "History",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) TextPrimary else TextTertiary,
                )
            }
        }
    }
}

private const val PANE_COUNT = 2
