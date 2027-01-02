/*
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
package com.android.gpstest.io

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import com.android.gpstest.library.util.PreferenceUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Records GPS fixes into a GPX track between an explicit [start] and [stop].
 *
 * - A new file (one track) is created only by [start]. Recording state lives in memory, so if the
 *   process is killed the recording simply ends there and the user has to press Start again.
 * - Fixes are buffered in memory and written in one batch every N minutes (user setting, 0 = every
 *   fix) to limit flash writes. The buffer is also written on [stop] and on [flush] (low memory,
 *   service shutdown).
 * - Points whose write failed (e.g. no space left) are kept and written before later ones. If that
 *   was the last write of a track, it's tried again a few times, then the Track screen shows it.
 * - A gap between fixes longer than the configured segment gap starts a new track segment.
 */
class GpxTrackRecorder(
    private val context: Context,
    private val prefs: SharedPreferences
) {
    data class State(
        val isRecording: Boolean = false,
        /** Wall clock start of the recording, for display */
        val startTime: Long = 0L,
        val pointCount: Int = 0,
        /** Where the file is, for display */
        val location: String = "",
        /** Wall clock time of the last write to the file, 0 if none yet */
        val lastWriteTime: Long = 0L,
        /** Points kept in memory, not yet written to the file */
        val pendingPoints: Int = 0,
        /** Points of ended tracks that couldn't be written, see [retrySaving] */
        val unsavedPoints: Int = 0
    )

    private var writer: GpxTrackWriter? = null
    private var queue: GpxWriteQueue<GpxTrackWriter.Point>? = null
    private val buffer = ArrayList<GpxTrackWriter.Point>()
    private var lastFixTime = Long.MIN_VALUE
    private var lastFlushElapsed = 0L
    private var pointCount = 0
    private var stats: GpxTrackStatsAccumulator? = null
    private var lastStatsSaveElapsed = 0L

    init {
        instance = this
        // If the app was ended in the middle of a write, repair that file
        io.execute { GpxTrackWriter.recover(context) }
    }

    val isRecording: Boolean
        get() = state.value.isRecording

    /**
     * Starts a new track in a new file.
     * @return false if the file could not be created
     */
    fun start(): Boolean {
        synchronized(lock) {
            if (writer != null) return true
            val now = Date()
            val w = GpxTrackWriter(context, PreferenceUtil.gpxIncludeSatellites(context, prefs))
            if (!w.create(now)) {
                return false
            }
            writer = w
            queue = GpxWriteQueue(w::append)
            buffer.clear()
            lastFixTime = Long.MIN_VALUE
            lastFlushElapsed = SystemClock.elapsedRealtime()
            pointCount = 0
            val acc = GpxTrackStatsAccumulator(w.displayLocation(), w.displayName, w.contentUri?.toString(), now.time)
            stats = acc
            _stats.value = acc.snapshot()
            lastStatsSaveElapsed = 0L
            _state.value = State(
                true, now.time, 0, w.displayLocation(), unsavedPoints = _state.value.unsavedPoints
            )
            Log.d(TAG, "Recording GPX track to ${w.displayLocation()}")
            return true
        }
    }

    /**
     * Writes any buffered points and ends the track. The file is already valid, nothing else to close.
     */
    fun stop() {
        synchronized(lock) {
            if (writer == null) return
            // The final batch is queued on the single IO thread and written after any earlier ones
            flushLocked()
            stats?.let { saveStatsLocked(it.snapshot()) }
            stats = null
            val w = writer
            writer = null
            queue = null
            Log.d(TAG, "Stopped GPX track ${w?.displayLocation()}")
            _state.value = State(unsavedPoints = _state.value.unsavedPoints)
        }
    }

    /**
     * Adds a fix to the track, with the GNSS context at that moment. Only GPS_PROVIDER fixes are recorded.
     */
    fun onLocation(location: Location, fix: GpxFixContext) {
        synchronized(lock) {
            if (writer == null || LocationManager.GPS_PROVIDER != location.provider) return
            val time = location.time
            if (time <= lastFixTime) return // duplicate or out of order
            val newSegment = lastFixTime == Long.MIN_VALUE ||
                    time - lastFixTime > PreferenceUtil.gpxSegmentGapMillis(context, prefs)
            lastFixTime = time
            buffer.add(GpxTrackWriter.Point(Location(location), fix, newSegment))
            pointCount++
            stats?.let {
                it.add(location, fix, newSegment)
                _stats.value = it.snapshot()
            }
            maybeFlushLocked()
            _state.value = _state.value.copy(
                pointCount = pointCount, pendingPoints = buffer.size + (queue?.size ?: 0)
            )
        }
    }

    /**
     * Called periodically so that buffered points are written even when no new fixes arrive.
     */
    fun tick() {
        synchronized(lock) {
            if (writer != null) maybeFlushLocked()
        }
    }

    /** Writes the buffer now, e.g. on low memory or service shutdown */
    fun flush() {
        synchronized(lock) {
            if (writer != null) flushLocked()
        }
    }

    private fun maybeFlushLocked() {
        val interval = PreferenceUtil.gpxWriteIntervalMillis(context, prefs)
        if (interval == 0L || SystemClock.elapsedRealtime() - lastFlushElapsed >= interval) {
            flushLocked()
        }
    }

    private fun flushLocked() {
        lastFlushElapsed = SystemClock.elapsedRealtime()
        val q = queue ?: return
        q.add(ArrayList(buffer))
        buffer.clear()
        if (q.size == 0) return
        write(q)
        // Keep the "last track" summary reasonably fresh, but don't write it more than once a minute
        val acc = stats
        if (acc != null && SystemClock.elapsedRealtime() - lastStatsSaveElapsed >= STATS_SAVE_INTERVAL_MS) {
            saveStatsLocked(acc.snapshot())
        }
    }

    /**
     * Writes what's waiting in the queue on the IO thread. If that fails while the track is being
     * recorded, the next write tries again; if the track has ended, this does, after a while.
     */
    private fun write(q: GpxWriteQueue<GpxTrackWriter.Point>, attempt: Int = 0) {
        io.execute {
            val error = q.drain()
            if (error != null) Log.e(TAG, "Unable to write GPX points, keeping them", error)
            synchronized(lock) {
                if (q === queue) {
                    val state = _state.value
                    _state.value = state.copy(
                        lastWriteTime = if (error == null) System.currentTimeMillis() else state.lastWriteTime,
                        pendingPoints = buffer.size + q.size
                    )
                    return@execute
                }
                unsaved.remove(q)
                if (error != null) {
                    unsaved.add(q)
                    RETRY_SECONDS.getOrNull(attempt)?.let {
                        io.schedule({ write(q, attempt + 1) }, it, TimeUnit.SECONDS)
                    }
                }
                _state.value = _state.value.copy(unsavedPoints = unsaved.sumOf { it.size })
            }
        }
    }

    private fun saveStatsLocked(snapshot: GpxTrackStats) {
        lastStatsSaveElapsed = SystemClock.elapsedRealtime()
        val file = lastTrackFile(context)
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(snapshot.toJson().toString())
                if (!tmp.renameTo(file)) {
                    file.writeText(snapshot.toJson().toString())
                    tmp.delete()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Unable to save track summary", e)
            }
        }
    }

    companion object {
        private const val TAG = "GpxTrackRecorder"

        // Shared by all recorders: the service, and with it the recorder, can end before the last
        // points are written, and start again while they still are
        private val lock = Any()
        private val io: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

        /** Queues of ended tracks with points that couldn't be written */
        private val unsaved = ArrayList<GpxWriteQueue<GpxTrackWriter.Point>>()

        /** Waits before trying again to write the last points of an ended track */
        private val RETRY_SECONDS = listOf(2L, 10L, 30L)

        // Holds the context of the whole app, not of a screen
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: GpxTrackRecorder? = null

        private val _state = MutableStateFlow(State())

        /** Recording state, observed by the UI and the notification */
        val state: StateFlow<State> = _state

        private const val STATS_SAVE_INTERVAL_MS = 60_000L
        private const val LAST_TRACK_FILE = "gpx_last_track.json"

        private val _stats = MutableStateFlow<GpxTrackStats?>(null)

        /** Statistics of the track being recorded, or of the last recorded track; null if none */
        val stats: StateFlow<GpxTrackStats?> = _stats

        /** Tries again to write the points of ended tracks that couldn't be written */
        fun retrySaving() {
            val recorder = instance ?: return
            // Not automatically again if this fails too: the user sees it
            synchronized(lock) { ArrayList(unsaved) }.forEach {
                recorder.write(it, RETRY_SECONDS.size)
            }
        }

        /**
         * Writes the buffered points and waits until they are in the file, e.g. before it's shared.
         * Blocks, so not on the main thread.
         * @return false if points are still missing in the file: the write failed, or took longer than
         * [timeoutMillis]
         */
        fun flushAndWait(timeoutMillis: Long): Boolean {
            instance?.flush()
            return waitForWrites(timeoutMillis)
        }

        /**
         * Ends the recording, if there is one, and waits until it's in the file. For the moment
         * before the app ends its own process, so this may block the main thread for a short time.
         */
        fun stopAndWait(timeoutMillis: Long): Boolean {
            // Also if the recording ended already: its last points may still wait to be written
            val end = SystemClock.elapsedRealtime() + timeoutMillis
            instance?.stop()
            if (waitForWrites(timeoutMillis)) return true
            // One more try, as there's no later one, in what's left of the time
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) return false
            retrySaving()
            return waitForWrites(left)
        }

        private fun waitForWrites(timeoutMillis: Long): Boolean = try {
            // The writes before this one are done when it runs
            io.submit(Runnable {}).get(timeoutMillis, TimeUnit.MILLISECONDS)
            // Points of a failed write are still in a queue
            synchronized(lock) { unsaved.isEmpty() && (instance?.queue?.size ?: 0) == 0 }
        } catch (e: TimeoutException) {
            Log.w(TAG, "Writing the GPX track takes longer than $timeoutMillis ms")
            false
        }

        private fun lastTrackFile(context: Context) = File(context.filesDir, LAST_TRACK_FILE)

        /**
         * Loads the summary of the last recorded track (e.g. after an app restart), unless a
         * track is already known in memory. Reads the file on the recorder's own thread; [stats]
         * has the summary when it's done.
         */
        fun loadLastTrack(context: Context) {
            if (_stats.value != null) return
            val file = lastTrackFile(context.applicationContext)
            io.execute {
                try {
                    if (_stats.value == null && file.exists()) {
                        val loaded = GpxTrackStats.fromJson(JSONObject(file.readText()))
                        // Unless a recording started in the meantime
                        _stats.compareAndSet(null, loaded)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Unable to load last track summary", e)
                }
            }
        }
    }
}
