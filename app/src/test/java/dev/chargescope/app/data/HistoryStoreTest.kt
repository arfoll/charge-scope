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

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HistoryStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sample(
        timestamp: Long,
        power: Float = 5.5f,
        voltage: Float = 4.2f,
        current: Float = 1.3f,
        temperature: Float = 30.5f,
        inputVoltage: Float = Float.NaN,
        charging: Boolean = true,
    ) = Sample(
        timestamp = timestamp,
        batteryPowerW = power,
        batteryVoltageV = voltage,
        batteryCurrentA = current,
        batteryTempC = temperature,
        inputVoltageV = inputVoltage,
        inputCurrentA = Float.NaN,
        inputPowerW = Float.NaN,
        batteryLevelPercent = 70f,
        charging = charging,
    )

    private fun assertSampleEquals(expected: Sample, actual: Sample) {
        assertEquals(expected.timestamp, actual.timestamp)
        assertEquals(expected.batteryPowerW, actual.batteryPowerW, 0f)
        assertEquals(expected.batteryVoltageV, actual.batteryVoltageV, 0f)
        assertEquals(expected.batteryCurrentA, actual.batteryCurrentA, 0f)
        assertEquals(expected.batteryTempC, actual.batteryTempC, 0f)
        assertEquals(expected.inputVoltageV, actual.inputVoltageV, 0f)
        assertEquals(expected.inputCurrentA, actual.inputCurrentA, 0f)
        assertEquals(expected.inputPowerW, actual.inputPowerW, 0f)
        assertEquals(expected.batteryLevelPercent, actual.batteryLevelPercent, 0f)
        assertEquals(expected.charging, actual.charging)
    }

    @Test
    fun `missing file loads as empty history`() {
        val store = HistoryStore(File(tempFolder.root, "missing.bin"))
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `history round trips including NaNs and negative values`() {
        val file = File(tempFolder.root, "history.bin")
        val store = HistoryStore(file)
        val samples = listOf(
            sample(1_000L, power = Float.NaN, voltage = 4.1f, current = Float.NaN, charging = false),
            sample(3_000L, power = 5.5f, inputVoltage = 8.9f),
            sample(5_000L, power = -4.25f, voltage = 3.9f, current = -1.1f, temperature = 31.2f, charging = false),
        )

        store.save(samples)
        val loaded = store.load()

        assertEquals(samples.size, loaded.size)
        for (i in samples.indices) assertSampleEquals(samples[i], loaded[i])
        assertTrue(loaded[0].batteryPowerW.isNaN())
        assertTrue(loaded[0].inputVoltageV.isNaN())
        assertFalse(loaded[0].charging)
    }

    @Test
    fun `saving and loading keep only the newest maxSamples records`() {
        val file = File(tempFolder.root, "trim.bin")
        val store = HistoryStore(file, maxSamples = 3)
        val samples = (1..5).map { sample(it * 1_000L, power = it.toFloat()) }

        store.save(samples)
        val loaded = store.load()

        assertEquals(listOf(3_000L, 4_000L, 5_000L), loaded.map { it.timestamp })
        assertEquals(listOf(3f, 4f, 5f), loaded.map { it.batteryPowerW })
    }

    @Test
    fun `overwriting an existing history replaces it cleanly`() {
        val file = File(tempFolder.root, "overwrite.bin")
        val store = HistoryStore(file)
        store.save((1..10).map { sample(it * 1_000L) })
        store.save(listOf(sample(20_000L, power = 9f)))

        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals(20_000L, loaded[0].timestamp)
        assertEquals(9f, loaded[0].batteryPowerW, 0f)
        assertFalse(File(file.parentFile, "overwrite.bin.tmp").exists())
    }

    @Test
    fun `a file with the wrong magic is ignored`() {
        val file = File(tempFolder.root, "magic.bin").apply { writeText("not a charge scope history file") }
        assertTrue(HistoryStore(file).load().isEmpty())
    }

    @Test
    fun `a truncated record yields an empty history instead of crashing`() {
        val file = File(tempFolder.root, "truncated.bin")
        val store = HistoryStore(file)
        store.save((1..3).map { sample(it * 1_000L) })
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 5))

        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `empty history round trips`() {
        val file = File(tempFolder.root, "empty.bin")
        val store = HistoryStore(file)
        store.save(emptyList())
        assertTrue(store.load().isEmpty())
        assertTrue(file.exists())
    }
}
