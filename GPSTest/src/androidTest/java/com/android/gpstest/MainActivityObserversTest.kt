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
package com.android.gpstest

import android.Manifest
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.android.gpstest.library.ui.SignalInfoViewModel
import com.android.gpstest.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** MainActivity observes the fix state once, however often it resumes */
@RunWith(AndroidJUnit4::class)
class MainActivityObserversTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        ).toTypedArray()
    )

    @Before
    fun checkForGps() {
        val locationManager = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(Context.LOCATION_SERVICE) as LocationManager
        // Some emulator images have no GPS
        assumeNotNull(locationManager.getProvider(LocationManager.GPS_PROVIDER))
    }

    /** LiveData only tells whether it has observers, so read how many from its private field */
    private fun observersOfFixState(activity: MainActivity): Int {
        val fixState = ViewModelProvider(activity)[SignalInfoViewModel::class.java].fixState
        val observers = LiveData::class.java.getDeclaredField("mObservers").apply {
            isAccessible = true
        }.get(fixState) as Iterable<*>
        return observers.count()
    }

    @Test
    fun resumingAddsNoObservers() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var first = 0
            scenario.onActivity { first = observersOfFixState(it) }
            repeat(3) {
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
            }
            scenario.onActivity { assertEquals(first, observersOfFixState(it)) }
        }
    }

    /** The Toast and the start of the service depend on it: both only when GNSS isn't running yet */
    private fun recreatedWhileRunning(activity: MainActivity): Boolean =
        MainActivity::class.java.getDeclaredField("recreatedWhileRunning").apply {
            isAccessible = true
        }.getBoolean(activity)

    private fun serviceRuns(activity: MainActivity): Boolean =
        (MainActivity::class.java.getDeclaredField("service").apply {
            isAccessible = true
        }.get(activity) as ForegroundOnlyLocationService?)?.isStarted == true

    @Test
    fun rotationKeepsGnssRunning() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue("GNSS starts with the activity", waitUntil(scenario, ::serviceRuns))
            var observers = 0
            scenario.onActivity { observers = observersOfFixState(it) }

            scenario.recreate()
            assertTrue("GNSS runs after the rotation", waitUntil(scenario, ::serviceRuns))
            scenario.onActivity {
                assertEquals(observers, observersOfFixState(it))
                assertFalse("only the first start is special", recreatedWhileRunning(it))
            }
        }
    }

    private fun waitUntil(
        scenario: ActivityScenario<MainActivity>, condition: (MainActivity) -> Boolean
    ): Boolean {
        val end = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < end) {
            var met = false
            scenario.onActivity { met = condition(it) }
            if (met) return true
            SystemClock.sleep(100)
        }
        return false
    }
}
