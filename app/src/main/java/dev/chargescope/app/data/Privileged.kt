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

/** Lifecycle of the optional privileged kernel-reading bridge (Shizuku). */
enum class PrivilegedState {
    CHECKING,
    SHIZUKU_NOT_INSTALLED,
    SHIZUKU_NOT_RUNNING,
    PERMISSION_NEEDED,
    PERMISSION_DENIED,
    STARTING,
    ACTIVE_SHELL,
    ACTIVE_ROOT,
    ERROR,
    UNAVAILABLE,
}

data class PrivilegedStatus(
    val state: PrivilegedState,
    val message: String = "",
    /** e.g. "Shizuku shell (UID 2000)" or "Shizuku root (UID 0)" while active. */
    val backendLabel: String? = null,
    val backendUid: Int? = null,
) {
    val isActive: Boolean
        get() = state == PrivilegedState.ACTIVE_SHELL || state == PrivilegedState.ACTIVE_ROOT
}

/**
 * Provides a [SysfsReader] over a fresh privileged kernel dump. Implementations may return null
 * at any time (Shizuku not installed, not running, permission not granted, service restarting),
 * in which case callers fall back to ordinary app-side sysfs reads.
 */
interface PrivilegedKernelSource {
    /** Reads a fresh privileged kernel dump, or null when the bridge is not active. */
    fun reader(): SysfsReader?

    /** Human-readable backend label while active, e.g. "Shizuku shell (UID 2000)". */
    fun label(): String?
}
