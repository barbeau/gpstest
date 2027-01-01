/*
 * Copyright (C) 2026 Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.library.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Cn0HistoryTest {

    private fun signal(
        gnssType: GnssType = GnssType.GALILEO,
        svid: Int = 6,
        cn0: Float = 40f,
        frequencyHz: Double? = 1575.42e6,
    ): SatelliteStatus {
        val status = SatelliteStatus(svid, gnssType, cn0, true, true, true, 45f, 90f)
        if (frequencyHz != null) {
            status.hasCarrierFrequency = true
            status.carrierFrequencyHz = frequencyHz
        }
        return status
    }

    /** The clock of the histories below */
    private var now = 0L

    private fun history(windowMillis: Long = Cn0History.DEFAULT_WINDOW_MILLIS) =
        Cn0History(windowMillis) { now }

    /** Adds [statuses] at [timeMillis] */
    private fun Cn0History.add(statuses: List<SatelliteStatus>, timeMillis: Long) {
        now = timeMillis
        add(statuses)
    }

    @Test
    fun keepsSamplesPerSignalInOrder() {
        val history = history()
        history.add(listOf(signal(cn0 = 40f), signal(cn0 = 28f, frequencyHz = 1176.45e6)), 1_000)
        history.add(listOf(signal(cn0 = 41f), signal(cn0 = 29f, frequencyHz = 1176.45e6)), 2_000)

        assertEquals(
            listOf(Cn0History.Sample(1_000, 40f), Cn0History.Sample(2_000, 41f)),
            history.get(signal())
        )
        assertEquals(
            listOf(29f),
            history.get(signal(frequencyHz = 1176.45e6)).drop(1).map { it.cn0DbHz }
        )
    }

    @Test
    fun dropsSamplesOlderThanTheWindow() {
        val history = history(windowMillis = 10_000)
        history.add(listOf(signal(cn0 = 30f)), 0)
        history.add(listOf(signal(cn0 = 31f)), 5_000)
        history.add(listOf(signal(cn0 = 32f)), 12_000)

        assertEquals(listOf(31f, 32f), history.get(signal()).map { it.cn0DbHz })
    }

    @Test
    fun forgetsSignalsThatDisappeared() {
        val history = history(windowMillis = 10_000)
        history.add(listOf(signal(svid = 21)), 0)
        history.add(listOf(signal(svid = 6)), 20_000)

        assertTrue(history.get(signal(svid = 21)).isEmpty())
        assertEquals(1, history.get(signal(svid = 6)).size)
    }

    @Test
    fun ringBufferKeepsOrderWhileGrowingAndWrapping() {
        // One sample per second for 10 minutes with a 100 s window: the buffer grows past its
        // initial capacity and wraps around many times
        val history = history(windowMillis = 100_000)
        for (second in 0..600) {
            history.add(listOf(signal(cn0 = (second % 40).toFloat() + 10f)), second * 1_000L)
        }
        val samples = history.get(signal())
        assertEquals(101, samples.size)
        assertEquals(500_000L, samples.first().timeMillis)
        assertEquals(600_000L, samples.last().timeMillis)
        assertEquals((500 % 40).toFloat() + 10f, samples.first().cn0DbHz)
        assertTrue(samples.zipWithNext().all { (a, b) -> b.timeMillis - a.timeMillis == 1_000L })
    }

    @Test
    fun defaultWindowIsOneHour() {
        assertEquals(3_600_000L, Cn0History().windowMillis)
    }

    @Test
    fun skipsSamplesWithoutCn0() {
        val history = history()
        history.add(listOf(signal(cn0 = SatelliteStatus.NO_DATA)), 1_000)
        assertTrue(history.get(signal()).isEmpty())
    }

    @Test
    fun keySeparatesConstellationsAndBandsButNotSmallFrequencyChanges() {
        assertNotEquals(
            Cn0History.key(signal(gnssType = GnssType.GALILEO)),
            Cn0History.key(signal(gnssType = GnssType.BEIDOU))
        )
        assertNotEquals(
            Cn0History.key(signal(frequencyHz = 1575.42e6)),
            Cn0History.key(signal(frequencyHz = 1176.45e6))
        )
        assertEquals(
            Cn0History.key(signal(frequencyHz = 1575.42e6)),
            Cn0History.key(signal(frequencyHz = 1575.4213e6))
        )
        assertNotEquals(
            Cn0History.key(signal(frequencyHz = null)),
            Cn0History.key(signal())
        )
        // Same satellite and 1575.42 MHz carrier, different codeType (e.g. GPS L1 C/A vs L1C)
        val l1Ca = signal(gnssType = GnssType.NAVSTAR, svid = 1).apply {
            hasCodeType = true
            codeType = "C"
        }
        val l1c = signal(gnssType = GnssType.NAVSTAR, svid = 1).apply {
            hasCodeType = true
            codeType = "L"
        }
        assertNotEquals(Cn0History.key(l1Ca), Cn0History.key(l1c))
    }

    /** Every add and clear counts as a change, also when the readings are the same */
    @Test
    fun version_countsChanges() {
        val history = history()
        val start = history.version
        history.add(listOf(signal(cn0 = 30f)), 1_000)
        history.add(listOf(signal(cn0 = 30f)), 2_000)
        assertEquals(start + 2, history.version)
        history.clear()
        assertEquals(start + 3, history.version)
    }

    /** The points of a line as "column:C/N0", with "|" where a segment starts */
    private fun Cn0Line.text() = (0 until size).joinToString(" ") {
        (if (startsSegment(it)) "|" else "") + "${column(it)}:${cn0DbHz(it)}"
    }

    @Test
    fun line_averagesPerColumn() {
        val history = history(windowMillis = 10_000)
        for (second in 1..10) history.add(listOf(signal(cn0 = 30f + second)), second * 1_000L)
        // 5 columns of 2 s, now (10 s) at the right edge; the sample at 1 s is 9 s old
        assertEquals("|0:31.5 1:33.5 2:35.5 3:37.5 4:39.5", history.line(signal(), 5, 10_000).text())
        // Two seconds later without reception: empty on the right. The sample at 2 s is now at the
        // very start of the window, so the first column averages three
        assertEquals("|0:33.0 1:35.5 2:37.5 3:39.5", history.line(signal(), 5, 12_000).text())
        // More columns than samples: one point each
        assertEquals(10, history.line(signal(), 100, 10_000).size)
    }

    /** The average next to the chart */
    @Test
    fun average_onlyWithinTheWindow() {
        val history = history(windowMillis = 60_000)
        listOf(0L to 10f, 50_000L to 30f, 60_000L to 40f).forEach { (time, cn0) ->
            history.add(listOf(signal(cn0 = cn0)), time)
        }
        assertEquals(80f / 3, history.average(signal(), 60_000)!!, 0.001f)
        assertEquals(35f, history.average(signal(), 61_000)!!, 0.001f)
        assertEquals(null, history.average(signal(), 200_000))
        assertEquals(null, history().average(signal(), 60_000))
    }

    @Test
    fun line_neverBridgesAGap() {
        val history = history(windowMillis = 100_000)
        listOf(1L to 20f, 2L to 22f, 7L to 40f, 8L to 42f).forEach { (second, cn0) ->
            history.add(listOf(signal(cn0 = cn0)), second * 1_000)
        }
        // Both sides in the same column (10 s): two points, not their average
        assertEquals("|0:21.0 |0:41.0", history.line(signal(), 10, 100_000).text())
        // In different columns
        assertEquals("|0:20.0 1:22.0 |6:40.0 7:42.0", history.line(signal(), 100, 100_000).text())
        // Not a gap if it's within the limit
        assertEquals("|0:31.0", history.line(signal(), 10, 100_000, gapMillis = 5_000).text())
    }

    @Test
    fun hasSamples_onlyWithinTheWindow() {
        val history = history(windowMillis = 10_000)
        history.add(listOf(signal()), 1_000)
        // Nothing added since, so nothing was dropped either
        now = 11_000
        assertTrue(history.hasSamples(signal()))
        now = 11_001
        assertEquals(false, history.hasSamples(signal()))
    }

    @Test
    fun line_isEmptyWithoutSamplesOrWidth() {
        val history = history()
        assertEquals(0, history.line(signal(), 100, 0).size)
        assertEquals(false, history.hasSamples(signal()))
        history.add(listOf(signal()), 1_000)
        assertTrue(history.hasSamples(signal()))
        // Before the chart is laid out
        assertEquals(0, history.line(signal(), 0, 1_000).size)
        history.clear()
        assertEquals(false, history.hasSamples(signal()))
    }
}
