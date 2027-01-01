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
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.android.gpstest.library.util.PreferenceUtils.isTrackingStarted
import com.android.gpstest.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** When MainActivity stops GNSS, with "Run in background" off */
@RunWith(AndroidJUnit4::class)
class MainActivityLifecycleTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        ).toTypedArray()
    )

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val backgroundKey = context.getString(R.string.pref_key_gnss_background)

    @Before
    fun runInBackgroundOff() {
        val locationManager =
            context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        // Some emulator images have no GPS
        assumeNotNull(locationManager.getProvider(LocationManager.GPS_PROVIDER))
        Application.prefs.edit(commit = true) { putBoolean(backgroundKey, false) }
    }

    @After
    fun resetSetting() = Application.prefs.edit(commit = true) { remove(backgroundKey) }

    private fun waitUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMillis
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > end) return false
            SystemClock.sleep(100)
        }
        return true
    }

    private fun waitForTracking(started: Boolean): Boolean =
        waitUntil { isTrackingStarted(Application.prefs) == started }

    /** The activity can only stop GNSS once it's connected to the service */
    private fun waitForService(scenario: ActivityScenario<MainActivity>): Boolean = waitUntil {
        var connected = false
        scenario.onActivity {
            connected = MainActivity::class.java.getDeclaredField("service")
                .apply { isAccessible = true }.get(it) != null
        }
        connected
    }

    @Test
    fun gnssStopsWhenHiddenButNotWhenPaused() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue("GNSS starts with the activity", waitForTracking(started = true))
            assertTrue("Connected to the service", waitForService(scenario))

            // Paused but visible, e.g. in split screen
            scenario.moveToState(Lifecycle.State.STARTED)
            assertFalse("GNSS runs while visible", stopsSoon())

            // Not visible any more
            scenario.moveToState(Lifecycle.State.CREATED)
            assertTrue("GNSS stops when hidden", waitForTracking(started = false))
        }
    }

    /** @return true if GNSS stopped within two seconds */
    private fun stopsSoon(): Boolean =
        waitUntil(timeoutMillis = 2_000) { !isTrackingStarted(Application.prefs) }
}
