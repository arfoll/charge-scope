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

package dev.chargescope.app.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import dev.chargescope.app.IChargeKernelService
import dev.chargescope.app.data.DumpSysfsReader
import dev.chargescope.app.data.KernelDumpCodec
import dev.chargescope.app.data.PrivilegedKernelSource
import dev.chargescope.app.data.PrivilegedState
import dev.chargescope.app.data.PrivilegedStatus
import dev.chargescope.app.data.SysfsReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * Optional bridge to Shizuku (https://shizuku.rikka.app) for real kernel reads.
 *
 * Shizuku lets an app run a small UserService with ADB-shell (UID 2000) or root (UID 0) identity.
 * That helper reads the charger protocol and USB kernel nodes the app process cannot, and returns
 * them as a [KernelDumpCodec]-encoded snapshot. Everything here is optional: when Shizuku is not
 * installed, not running, or permission was not granted, [reader] returns null and the rest of
 * the app falls back to its normal public-API readings plus clearly labelled estimates.
 */
class ShizukuKernelBridge(context: Context) : PrivilegedKernelSource {
    private val appContext = context.applicationContext
    private val _status = MutableStateFlow(
        PrivilegedStatus(PrivilegedState.CHECKING, "Checking for Shizuku…"),
    )
    val status: StateFlow<PrivilegedStatus> = _status.asStateFlow()

    private val userServiceArgs: Shizuku.UserServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(appContext.packageName, ChargeKernelService::class.java.name),
    )
        .daemon(false)
        .processNameSuffix("kernel")
        .tag(SERVICE_TAG)
        .version(SERVICE_VERSION)

    @Volatile
    private var service: IChargeKernelService? = null
    private var binding = false
    private var closed = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        // A (re)started Shizuku server means any previous helper binder is gone.
        service = null
        binding = false
        refresh()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        service = null
        binding = false
        refresh()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                refresh()
            } else {
                _status.value = PrivilegedStatus(
                    PrivilegedState.PERMISSION_DENIED,
                    "Shizuku access was denied. Tap Grant access to try again, or allow Charge Scope in the Shizuku app.",
                )
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            if (closed) return
            if (binder == null || !binder.pingBinder()) {
                service = null
                _status.value = PrivilegedStatus(
                    PrivilegedState.ERROR,
                    "Shizuku returned an invalid helper binder. Tap Re-check to try again.",
                )
                return
            }
            service = IChargeKernelService.Stub.asInterface(binder)
            publishActive()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binding = false
            service = null
            if (closed) return
            if (Shizuku.pingBinder()) {
                _status.value = PrivilegedStatus(
                    PrivilegedState.ERROR,
                    "The privileged helper disconnected. Tap Re-check to reconnect.",
                )
            } else {
                refresh()
            }
        }
    }

    init {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            _status.value = PrivilegedStatus(
                PrivilegedState.UNAVAILABLE,
                "Shizuku integration is unavailable in this build.",
            )
        }
        refresh()
    }

    /** Re-evaluates Shizuku availability, permission and helper binding state. */
    fun refresh() {
        if (closed) return
        try {
            if (!Shizuku.pingBinder()) {
                service = null
                binding = false
                val installed = isShizukuManagerInstalled()
                _status.value = if (installed) {
                    PrivilegedStatus(
                        PrivilegedState.SHIZUKU_NOT_RUNNING,
                        "Shizuku is installed but not running. Start it from the Shizuku app " +
                            "(wireless debugging or ADB), then tap Re-check.",
                    )
                } else {
                    PrivilegedStatus(
                        PrivilegedState.SHIZUKU_NOT_INSTALLED,
                        "Shizuku isn’t installed. Install it or Sui (Magisk) to unlock real kernel reads.",
                    )
                }
                return
            }

            if (Shizuku.isPreV11()) {
                _status.value = PrivilegedStatus(
                    PrivilegedState.UNAVAILABLE,
                    "This Shizuku version is too old. Version 11 or newer is required.",
                )
                return
            }

            val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                val deniedBefore = runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
                _status.value = PrivilegedStatus(
                    if (deniedBefore) PrivilegedState.PERMISSION_DENIED else PrivilegedState.PERMISSION_NEEDED,
                    if (deniedBefore) {
                        "Shizuku permission was denied before. Tap Grant access, or allow Charge Scope in the Shizuku app."
                    } else {
                        "Shizuku is running. Tap Grant access to let Charge Scope read charger and USB kernel nodes."
                    },
                )
                return
            }

            if (service != null) {
                publishActive()
                return
            }
            if (binding) {
                _status.value = PrivilegedStatus(PrivilegedState.STARTING, "Starting the privileged helper…")
                return
            }

            binding = true
            _status.value = PrivilegedStatus(PrivilegedState.STARTING, "Starting the privileged helper…")
            try {
                Shizuku.bindUserService(userServiceArgs, connection)
            } catch (t: Throwable) {
                binding = false
                _status.value = PrivilegedStatus(
                    PrivilegedState.ERROR,
                    "Could not start the Shizuku helper: ${t.message ?: t.javaClass.simpleName}",
                )
            }
        } catch (t: Throwable) {
            binding = false
            _status.value = PrivilegedStatus(
                PrivilegedState.ERROR,
                "Shizuku check failed: ${t.message ?: t.javaClass.simpleName}",
            )
        }
    }

    /** Requests Shizuku permission, or re-binds if permission is already granted. */
    fun requestPermission() {
        if (closed) return
        try {
            if (!Shizuku.pingBinder()) {
                refresh()
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refresh()
                return
            }
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (t: Throwable) {
            _status.value = PrivilegedStatus(
                PrivilegedState.ERROR,
                "Could not request Shizuku permission: ${t.message ?: t.javaClass.simpleName}",
            )
        }
    }

    override fun reader(): SysfsReader? {
        val current = service ?: return null
        return try {
            val dump = KernelDumpCodec.decode(current.readKernelDump()) ?: return null
            DumpSysfsReader(dump)
        } catch (t: Throwable) {
            service = null
            binding = false
            if (!closed) {
                _status.value = PrivilegedStatus(
                    PrivilegedState.ERROR,
                    "Privileged kernel read failed: ${t.message ?: t.javaClass.simpleName}. Tap Re-check to reconnect.",
                )
            }
            null
        }
    }

    override fun label(): String? {
        val current = _status.value
        return if (current.isActive) current.backendLabel else null
    }

    /** Unbinds the helper and removes Shizuku listeners. Called from ViewModel.onCleared. */
    fun close() {
        if (closed) return
        closed = true
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
        service = null
        binding = false
        runCatching {
            if (Shizuku.pingBinder()) {
                Shizuku.unbindUserService(userServiceArgs, connection, true)
            }
        }
    }

    private fun publishActive() {
        val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
        val root = uid == 0
        val displayUid = if (uid >= 0) uid else 2000
        val label = if (root) "Shizuku root (UID 0)" else "Shizuku shell (UID $displayUid)"
        _status.value = PrivilegedStatus(
            state = if (root) PrivilegedState.ACTIVE_ROOT else PrivilegedState.ACTIVE_SHELL,
            message = "Active — direct kernel reads via $label.",
            backendLabel = label,
            backendUid = uid.takeIf { it >= 0 },
        )
    }

    private fun isShizukuManagerInstalled(): Boolean = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(
                SHIZUKU_MANAGER_PACKAGE,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(SHIZUKU_MANAGER_PACKAGE, 0)
        }
        info != null
    } catch (_: Throwable) {
        false
    }

    companion object {
        const val SHIZUKU_MANAGER_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val REQUEST_CODE = 4201
        private const val SERVICE_TAG = "charge-scope-kernel"
        private const val SERVICE_VERSION = 1
    }
}
