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

import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import kotlin.math.roundToLong

/**
 * Keeps the C/N0 of each signal (satellite and carrier frequency) for the last [windowMillis], so
 * the Status screen can show how a signal's strength changed.
 *
 * Samples are stored per signal in primitive ring buffers (12 bytes per sample) instead of objects,
 * so an hour at one sample per second stays at about 4 MB for 80 signals in view.
 *
 * @param windowMillis how far back it goes
 * @param clockMillis the clock, in milliseconds. By default the time since the phone was started,
 * which also counts while the phone sleeps (System.nanoTime() doesn't: samples from before would
 * look recent afterwards)
 */
class Cn0History(
    val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val clockMillis: () -> Long = { SystemClock.elapsedRealtime() },
) {
    data class Sample(val timeMillis: Long, val cn0DbHz: Float)

    private val signals = HashMap<String, SignalBuffer>()

    /**
     * Counts the changes ([add], [clear]). Equal readings in a row leave the satellite statuses
     * unchanged, so a chart can't follow those alone; it reads this to redraw on every update.
     */
    @Volatile
    var version = 0L
        private set

    /**
     * Now, on the clock of the history. The charts use it too, so their right edge is "now" and a
     * time without reception shows up as empty space at the end.
     */
    fun nowMillis(): Long = clockMillis()

    /** Adds the C/N0 of all [statuses] now and drops samples older than the window */
    @Synchronized
    fun add(statuses: List<SatelliteStatus>) {
        val nowMillis = nowMillis()
        statuses.forEach { status ->
            if (status.cn0DbHz == SatelliteStatus.NO_DATA) return@forEach
            signals.getOrPut(key(status)) { SignalBuffer() }.add(nowMillis, status.cn0DbHz)
        }
        val oldest = nowMillis - windowMillis
        val iterator = signals.values.iterator()
        while (iterator.hasNext()) {
            val buffer = iterator.next()
            buffer.dropOlderThan(oldest)
            if (buffer.size == 0) iterator.remove()
        }
        version++
    }

    /**
     * Whether there are samples of the signal of [status] within the window. Old ones are only
     * dropped when new ones are added, so a signal can still have some that are older
     */
    @Synchronized
    fun hasSamples(status: SatelliteStatus): Boolean {
        val buffer = signals[key(status)] ?: return false
        return buffer.size > 0 && buffer.timeAt(buffer.size - 1) >= nowMillis() - windowMillis
    }

    /**
     * The samples of the signal of [status] as a line for a chart that is [columns] pixels wide,
     * with [nowMillis] at its right edge and the window before it. With an hour of history there
     * are more samples than pixels, so they're averaged per pixel column.
     *
     * The line starts anew where the signal wasn't received for more than [gapMillis]. The columns
     * are averaged on each side of a gap separately, so a gap is never bridged, even when both
     * sides are in neighbouring columns or in the same one.
     *
     * Reads the samples right from their arrays: a chart is drawn every second, and an object per
     * sample would add up to thousands per second and signal.
     */
    @Synchronized
    fun line(
        status: SatelliteStatus,
        columns: Int,
        nowMillis: Long,
        gapMillis: Long = DEFAULT_GAP_MILLIS,
    ): Cn0Line {
        val line = Cn0Line()
        val buffer = signals[key(status)] ?: return line
        if (columns <= 0) return line
        val columnMillis = windowMillis.toDouble() / columns
        var previousTime = 0L
        // The column being averaged
        var column = -1
        var sum = 0f
        var count = 0
        var startsSegment = true
        for (i in 0 until buffer.size) {
            val time = buffer.timeAt(i)
            val age = nowMillis - time
            if (age < 0 || age > windowMillis) continue
            val sampleColumn = (columns - 1 - (age / columnMillis).toInt()).coerceIn(0, columns - 1)
            val gap = count > 0 && time - previousTime > gapMillis
            if (count > 0 && (gap || sampleColumn != column)) {
                line.add(column, sum / count, startsSegment)
                startsSegment = gap
                sum = 0f
                count = 0
            }
            column = sampleColumn
            sum += buffer.valueAt(i)
            count++
            previousTime = time
        }
        if (count > 0) line.add(column, sum / count, startsSegment)
        return line
    }

    /** Samples of the signal of [status], oldest first, one object each: for tests */
    @VisibleForTesting
    @Synchronized
    fun get(status: SatelliteStatus): List<Sample> {
        val buffer = signals[key(status)] ?: return emptyList()
        return List(buffer.size) { Sample(buffer.timeAt(it), buffer.valueAt(it)) }
    }

    @Synchronized
    fun clear() {
        signals.clear()
        version++
    }

    /**
     * Average C/N0 of the signal of [status] over the window before [nowMillis], or null
     * without samples in it
     */
    @Synchronized
    fun average(status: SatelliteStatus, nowMillis: Long): Float? {
        val buffer = signals[key(status)] ?: return null
        var sum = 0.0
        var count = 0
        for (i in 0 until buffer.size) {
            if (nowMillis - buffer.timeAt(i) in 0..windowMillis) {
                sum += buffer.valueAt(i)
                count++
            }
        }
        return if (count > 0) (sum / count).toFloat() else null
    }

    /** Growable ring buffer of (time, C/N0) pairs, oldest first */
    private class SignalBuffer {
        private var times = LongArray(INITIAL_CAPACITY)
        private var values = FloatArray(INITIAL_CAPACITY)
        private var start = 0
        var size = 0
            private set

        fun add(timeMillis: Long, cn0: Float) {
            if (size == times.size) grow()
            val index = (start + size) % times.size
            times[index] = timeMillis
            values[index] = cn0
            size++
        }

        fun dropOlderThan(oldestMillis: Long) {
            while (size > 0 && times[start] < oldestMillis) {
                start = (start + 1) % times.size
                size--
            }
        }

        fun timeAt(i: Int): Long = times[(start + i) % times.size]

        fun valueAt(i: Int): Float = values[(start + i) % values.size]

        private fun grow() {
            val newTimes = LongArray(times.size * 2)
            val newValues = FloatArray(values.size * 2)
            for (i in 0 until size) {
                newTimes[i] = timeAt(i)
                newValues[i] = valueAt(i)
            }
            times = newTimes
            values = newValues
            start = 0
        }
    }

    companion object {
        /**
         * One hour. At one sample per second that's 3600 samples per signal, about 4 MB for
         * 80 signals in view.
         */
        const val DEFAULT_WINDOW_MILLIS = 60 * 60_000L

        /** A signal that wasn't received for longer than this has a gap in its [line] */
        const val DEFAULT_GAP_MILLIS = 3_000L

        private const val INITIAL_CAPACITY = 64

        /**
         * Identifies a signal: constellation, SBAS system, satellite ID, carrier frequency
         * (rounded to 100 kHz so that small variations in the reported frequency don't split it),
         * and signal code type when reported (API 37+, e.g. to separate L1 C/A from L1C at
         * 1575.42 MHz)
         */
        fun key(status: SatelliteStatus): String {
            val band = if (status.hasCarrierFrequency) {
                (status.carrierFrequencyHz / 1e5).roundToLong().toString()
            } else {
                "-"
            }
            val code = if (status.hasCodeType && !status.codeType.isNullOrEmpty()) {
                "_${status.codeType}"
            } else {
                ""
            }
            return "${status.gnssType.name}_${status.sbasType.name}_${status.svid}_$band$code"
        }
    }
}

/**
 * The C/N0 of a signal as the points of a line, from left to right: per point the pixel column,
 * the average C/N0 there, and whether a new segment starts with it (at the first point and after a
 * gap). See [Cn0History.line].
 */
class Cn0Line {
    private var columns = IntArray(INITIAL_CAPACITY)
    private var values = FloatArray(INITIAL_CAPACITY)
    private var starts = BooleanArray(INITIAL_CAPACITY)
    var size = 0
        private set

    fun column(i: Int): Int = columns[i]

    fun cn0DbHz(i: Int): Float = values[i]

    fun startsSegment(i: Int): Boolean = starts[i]

    internal fun add(column: Int, cn0DbHz: Float, startsSegment: Boolean) {
        if (size == columns.size) {
            columns = columns.copyOf(size * 2)
            values = values.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
        }
        columns[size] = column
        values[size] = cn0DbHz
        starts[size] = startsSegment
        size++
    }

    private companion object {
        const val INITIAL_CAPACITY = 64
    }
}
