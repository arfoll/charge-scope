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

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Small binary persistence layer for recent history. The whole ring buffer is rewritten to a
 * temporary file and renamed into place, so a crash mid-write cannot corrupt the previous file.
 */
class HistoryStore(
    private val file: File,
    private val maxSamples: Int = Sample.MAX_SAMPLES,
) {
    @Synchronized
    fun load(): List<Sample> {
        if (!file.exists() || !file.canRead()) return emptyList()
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val magic = ByteArray(MAGIC.size)
                input.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return emptyList()
                val version = input.readInt()
                if (version != VERSION) return emptyList()
                val count = input.readInt()
                if (count < 0 || count > MAX_FILE_RECORDS) return emptyList()

                val loaded = ArrayList<Sample>(minOf(count, maxSamples))
                for (index in 0 until count) {
                    val timestamp = input.readLong()
                    val power = input.readFloat().finiteOrNaN()
                    val voltage = input.readFloat().finiteOrNaN()
                    val current = input.readFloat().finiteOrNaN()
                    val temperature = input.readFloat().finiteOrNaN()
                    val inputVoltage = input.readFloat().finiteOrNaN()
                    val inputCurrent = input.readFloat().finiteOrNaN()
                    val inputPower = input.readFloat().finiteOrNaN()
                    val level = input.readFloat().finiteOrNaN()
                    val charging = input.readBoolean()
                    if (timestamp > 0L) {
                        loaded += Sample(
                            timestamp = timestamp,
                            batteryPowerW = power,
                            batteryVoltageV = voltage,
                            batteryCurrentA = current,
                            batteryTempC = temperature,
                            inputVoltageV = inputVoltage,
                            inputCurrentA = inputCurrent,
                            inputPowerW = inputPower,
                            batteryLevelPercent = level,
                            charging = charging,
                        )
                    }
                }
                loaded.takeLast(maxSamples)
            }
        } catch (_: IOException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    @Synchronized
    fun save(samples: List<Sample>) {
        val trimmed = samples.takeLast(maxSamples)
        val parent = file.parentFile
        try {
            if (parent != null && !parent.exists()) parent.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { output ->
                output.write(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(trimmed.size)
                for (sample in trimmed) {
                    output.writeLong(sample.timestamp)
                    output.writeFloat(sample.batteryPowerW)
                    output.writeFloat(sample.batteryVoltageV)
                    output.writeFloat(sample.batteryCurrentA)
                    output.writeFloat(sample.batteryTempC)
                    output.writeFloat(sample.inputVoltageV)
                    output.writeFloat(sample.inputCurrentA)
                    output.writeFloat(sample.inputPowerW)
                    output.writeFloat(sample.batteryLevelPercent)
                    output.writeBoolean(sample.charging)
                }
            }
            if (file.exists() && !file.delete()) {
                // If an old file cannot be removed, try overwriting it directly below.
                temp.copyTo(file, overwrite = true)
                temp.delete()
            } else if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        } catch (_: IOException) {
            // History is a convenience; never crash the live monitor because a write failed.
        } catch (_: SecurityException) {
            // Same as above.
        }
    }

    private companion object {
        val MAGIC = byteArrayOf('C'.code.toByte(), 'S'.code.toByte(), 'H'.code.toByte(), '1'.code.toByte())
        const val VERSION = 1
        const val MAX_FILE_RECORDS = 100_000

        fun Float.finiteOrNaN(): Float = if (isFinite()) this else Float.NaN
    }
}
