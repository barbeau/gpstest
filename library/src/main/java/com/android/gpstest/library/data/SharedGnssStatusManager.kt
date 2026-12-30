/*
 * Copyright 2019-2021 Google LLC, Sean Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.library.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.android.gpstest.library.util.PreferenceUtil.minTimeMillis
import com.android.gpstest.library.util.hasPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.shareIn
import java.util.concurrent.TimeUnit

private const val TAG = "SharedGnssStatusManager"

/**
 * Wraps the GnssStatus updates in callbackFlow
 *
 * Derived in part from https://github.com/android/location-samples/blob/main/LocationUpdatesBackgroundKotlin/app/src/main/java/com/google/android/gms/location/sample/locationupdatesbackgroundkotlin/data/MyLocationManager.kt
 * and https://github.com/googlecodelabs/kotlin-coroutines/blob/master/ktx-library-codelab/step-06/myktxlibrary/src/main/java/com/example/android/myktxlibrary/LocationUtils.kt
 */
class SharedGnssStatusManager constructor(
    private val context: Context,
    externalScope: CoroutineScope,
    prefs: SharedPreferences
) {
    // State of GnssStatus
    private val _statusState = MutableStateFlow<GnssStatusState>(GnssStatusState.Stopped)
    val statusState: StateFlow<GnssStatusState> = _statusState

    // State of ongoing GNSS fix
    private val _fixState = MutableStateFlow<FixState>(FixState.NotAcquired)
    val fixState: StateFlow<FixState> = _fixState

    // State of first GNSS fix
    private val _firstFixState = MutableStateFlow<FirstFixState>(FirstFixState.NotAcquired)
    val firstFixState: StateFlow<FirstFixState> = _firstFixState

    @ExperimentalCoroutinesApi
    @SuppressLint("MissingPermission")
    private val _gnssStatusUpdates = callbackFlow {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val registeredNanos = SystemClock.elapsedRealtimeNanos()
        val callback: GnssStatus.Callback = object : GnssStatus.Callback() {
            override fun onStarted() {
                _firstFixState.value =
                    _firstFixState.value.afterStart(SystemClock.elapsedRealtime())
                _statusState.value = GnssStatusState.Started
            }

            override fun onStopped() {
                _firstFixState.value = _firstFixState.value.afterStop()
                _statusState.value = GnssStatusState.Stopped
                // Doesn't end the session: with an update interval of 10 s or more, Android stops
                // GNSS after each fix. See the receiver below for Location being turned off
            }

            override fun onFirstFix(ttffMillis: Int) {
                _firstFixState.value =
                    _firstFixState.value.afterFix(ttffMillis, SystemClock.elapsedRealtime())
                _fixState.value = FixState.Acquired
            }

            override fun onSatelliteStatusChanged(status: GnssStatus) {
                val location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                if (location != null) {
                    _fixState.value = checkHaveFix(context, location, prefs)
                    // Not a last known location from before, e.g. right after a quick restart
                    if (location.elapsedRealtimeNanos >= registeredNanos) {
                        _firstFixState.value = _firstFixState.value.afterLocation()
                    }
                } else {
                    _fixState.value = FixState.NotAcquired
                }
                //Log.d(TAG, "New gnssStatus: ${status}")
                // Send the new location to the Flow observers
                trySend(status)
            }
        }

        // Forgets the first fix when Location is turned off. onStopped() isn't enough for that, as
        // GNSS may be stopped already then, between two periodic fixes
        val providerReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    _firstFixState.value = FirstFixState.NotAcquired
                }
            }
        }
        context.registerReceiver(
            providerReceiver,
            IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
        )

        val hasPermission = context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!hasPermission) close()

        Log.d(TAG, "Starting GnssStatus updates")

        // Android doesn't replay onStarted() to a new callback if GNSS is already running (e.g.,
        // for another app), so start waiting now. Set before registering, so that it can't race
        // with the callback on the main thread. While Location is off, onStarted() begins the wait.
        if (hasPermission && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            _firstFixState.compareAndSet(
                FirstFixState.NotAcquired,
                FirstFixState.Waiting(SystemClock.elapsedRealtime(), sinceRegistration = true)
            )
            // Location may have been turned off, and the receiver above run, since the check
            if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                _firstFixState.value = FirstFixState.NotAcquired
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(
                    ContextCompat.getMainExecutor(context),
                    callback
                )
            } else {
                locationManager.registerGnssStatusCallback(
                    callback,
                    Handler(Looper.getMainLooper())
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception in location flow: $e")
            _firstFixState.value = FirstFixState.NotAcquired
            close() // in case of exception, close the Flow
        }

        awaitClose {
            Log.d(TAG, "Stopping GnssStatus updates")
            locationManager.unregisterGnssStatusCallback(callback) // clean up when Flow collection ends
            context.unregisterReceiver(providerReceiver)
            _fixState.value = FixState.NotAcquired
            _firstFixState.value = FirstFixState.NotAcquired
        }
    }.shareIn(
        externalScope,
        replay = 0,
        started = SharingStarted.WhileSubscribed()
    )

    /**
     * Returns a flow of GnssStatus backed by the Android system GnssStatus API.
     *
     * Note that for other flows in this class to return up-to-date data this flow must be active.
     */
    @ExperimentalCoroutinesApi
    fun statusFlow(): Flow<GnssStatus> {
        return _gnssStatusUpdates
    }

    /**
     * Forgets the first fix, e.g. for a cold start after the assistance data was deleted: the
     * status flow may stay active then, and a recreated Activity would show the old one again
     */
    fun clearFirstFix() {
        _firstFixState.value = FirstFixState.NotAcquired
    }
}

private fun checkHaveFix(context: Context, location: Location, prefs: SharedPreferences): FixState {
    val threshold = if (minTimeMillis(context, prefs) >= 1000L) {
        // Use two requested update intervals (it missed two updates)
        TimeUnit.MILLISECONDS.toNanos(minTimeMillis(context, prefs) * 2)
    } else {
        // Most Android devices can't refresh faster than 1Hz, so use 1.5 seconds - see #544
        TimeUnit.MILLISECONDS.toNanos(1500)
    }
    val nanosSinceFix = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
    return if (nanosSinceFix > threshold) {
        // We lost the GNSS fix
        FixState.NotAcquired
    } else {
        // We have a GNSS fix
        FixState.Acquired
    }
}

// Started/stopped states
sealed class GnssStatusState {
    object Started : GnssStatusState()
    object Stopped : GnssStatusState()
}

// GNSS ongoing fix acquired states
sealed class FixState {
    object Acquired : FixState()
    object NotAcquired : FixState()
}

// GNSS first fix state
sealed class FirstFixState {
    /**
     * @param startElapsedMillis [android.os.SystemClock.elapsedRealtime] when the wait began
     * @param sinceRegistration true if the platform didn't report that GNSS started, so it may have
     * been running, and may even have had a fix, before we registered for updates
     */
    data class Waiting(
        val startElapsedMillis: Long,
        val sinceRegistration: Boolean = false
    ) : FirstFixState()

    /** There's a fix, but the first one was before we registered for updates: no TTFF to show */
    object Unavailable : FirstFixState()

    /**
     * @param ttffMillis time to first fix reported by the platform
     * @param elapsedRealtimeMillis [android.os.SystemClock.elapsedRealtime] when the first fix
     * arrived, kept with the state so that a screen created later (e.g. a reopened Activity while
     * tracking continues in the background) counts the time since first fix from the real moment
     */
    data class Acquired(val ttffMillis: Int, val elapsedRealtimeMillis: Long) : FirstFixState()
    object NotAcquired : FirstFixState()

    /**
     * The state after GNSS started. Keeps an earlier first fix, as with an update interval of 10 s
     * or more GNSS starts again for every fix.
     */
    fun afterStart(elapsedRealtimeMillis: Long): FirstFixState =
        this as? Acquired ?: Waiting(elapsedRealtimeMillis)

    /**
     * The state after a new location arrived. Android doesn't replay onFirstFix() either, so when we
     * joined a session that already had its first fix, this is all that ends the wait. If the first
     * fix is still reported after this, [afterFix] takes over.
     */
    fun afterLocation(): FirstFixState =
        if (this is Waiting && sinceRegistration) Unavailable else this

    /** The state after GNSS stopped, which ends a wait but doesn't forget an earlier first fix. */
    fun afterStop(): FirstFixState = if (this is Waiting) NotAcquired else this

    /**
     * The state after the platform reported a "first" fix. With an update interval of 10 s or
     * more it does so for every fix, as it stops GNSS in between: then the TTFF is the latest one,
     * but the time since first fix keeps counting from the first.
     */
    fun afterFix(ttffMillis: Int, elapsedRealtimeMillis: Long) = Acquired(
        ttffMillis,
        (this as? Acquired)?.elapsedRealtimeMillis ?: elapsedRealtimeMillis
    )
}