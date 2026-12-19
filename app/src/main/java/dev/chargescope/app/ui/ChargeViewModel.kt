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

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.chargescope.app.data.BatteryRepository
import dev.chargescope.app.data.ChargeSnapshot
import dev.chargescope.app.data.HistoryStore
import dev.chargescope.app.data.PrivilegedStatus
import dev.chargescope.app.data.Sample
import dev.chargescope.app.privileged.ShizukuKernelBridge
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Owns the polling loop, the latest reading, and the one-hour rolling history.
 *
 * Readings are polled once a second while the UI is started; a history sample is appended every
 * two seconds. History is saved every few samples and again whenever polling stops.
 */
class ChargeViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val privilegedBridge = ShizukuKernelBridge(application)
    val privilegedStatus: StateFlow<PrivilegedStatus> = privilegedBridge.status
    private val repository = BatteryRepository(application, privilegedSource = privilegedBridge)
    private val historyStore = HistoryStore(File(application.filesDir, HISTORY_FILE))

    private val _invertPolarity = MutableStateFlow(prefs.getBoolean(KEY_INVERT_POLARITY, false))
    val invertPolarity: StateFlow<Boolean> = _invertPolarity.asStateFlow()

    // History is stored in Android's documented polarity so toggling the correction flips both
    // the live reading and the graphs consistently.
    private val rawSamples = MutableStateFlow(historyStore.load())
    private val rawSnapshot = MutableStateFlow<ChargeSnapshot?>(null)
    private var lastSampleAt: Long = rawSamples.value.lastOrNull()?.timestamp ?: 0L
    private var samplesSinceSave = 0

    val snapshot: StateFlow<ChargeSnapshot?> = combine(rawSnapshot, _invertPolarity) { raw, inverted ->
        raw?.withInvertedPolarity(inverted)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val samples: StateFlow<List<Sample>> = combine(rawSamples, _invertPolarity) { list, inverted ->
        if (inverted) list.map { it.withInvertedPolarity(true) } else list
    }.stateIn(viewModelScope, SharingStarted.Eagerly, rawSamples.value)

    /**
     * Runs until the caller's coroutine is cancelled (the UI leaves the STARTED state). The
     * finally block always persists the latest history, including on rotation or app backgrounding.
     */
    suspend fun poll() {
        try {
            while (currentCoroutineContext().isActive) {
                refresh()
                delay(POLL_INTERVAL_MS)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                historyStore.save(rawSamples.value)
            }
        }
    }

    private suspend fun refresh() {
        val raw = withContext(Dispatchers.IO) {
            runCatching { repository.read() }.getOrNull()
        } ?: return

        rawSnapshot.value = raw
        val now = raw.timestamp
        val last = lastSampleAt
        if (last == 0L || now - last >= Sample.SAMPLE_INTERVAL_MS || now < last) {
            var history = rawSamples.value
            if (now < last) {
                // The wall clock moved backwards; discard samples that are now in the future.
                history = history.filter { it.timestamp <= now }
            }
            val updated = (history + raw.toSample()).takeLast(Sample.MAX_SAMPLES)
            rawSamples.value = updated
            lastSampleAt = now
            samplesSinceSave += 1
            if (samplesSinceSave >= SAVE_EVERY_SAMPLES) {
                samplesSinceSave = 0
                withContext(Dispatchers.IO) { historyStore.save(updated) }
            }
        }
    }

    fun setInvertPolarity(inverted: Boolean) {
        if (_invertPolarity.value == inverted) return
        _invertPolarity.value = inverted
        prefs.edit().putBoolean(KEY_INVERT_POLARITY, inverted).apply()
    }

    /** Requests Shizuku access, or re-binds the helper if permission is already granted. */
    fun requestPrivilegedAccess() {
        privilegedBridge.requestPermission()
    }

    /** Re-checks Shizuku installation, service, permission and helper binding. */
    fun refreshPrivilegedAccess() {
        privilegedBridge.refresh()
    }

    override fun onCleared() {
        privilegedBridge.close()
        super.onCleared()
    }

    private companion object {
        const val PREFS_NAME = "charge_scope_settings"
        const val KEY_INVERT_POLARITY = "invert_polarity"
        const val HISTORY_FILE = "history.bin"
        const val POLL_INTERVAL_MS = 1_000L
        const val SAVE_EVERY_SAMPLES = 10
    }
}
