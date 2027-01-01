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
import android.os.ParcelFileDescriptor
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.android.gpstest.library.data.FixState
import com.android.gpstest.library.data.SharedGnssStatusManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Turns Location off and on in the settings of the emulator */
@RunWith(AndroidJUnit4ClassRunner::class)
class SharedGnssStatusManagerTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val locationManager = instrumentation.targetContext
        .getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun turnLocation(on: Boolean) {
        val setting = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            "location_mode ${if (on) 3 else 0}"
        } else {
            // The mode only followed from the list of providers then
            "location_providers_allowed ${if (on) "+gps" else "-gps"}"
        }
        val output = instrumentation.uiAutomation
            .executeShellCommand("settings put secure $setting")
        // Reading to the end waits until the command is done
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    @Before
    fun turnLocationOn() {
        turnLocation(on = true)
        val end = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) &&
            System.currentTimeMillis() < end
        ) {
            Thread.sleep(100)
        }
        // Some emulator images have no GPS
        assumeTrue(locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER))
    }

    @After
    fun turnLocationBackOn() = turnLocation(on = true)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun noFixOnceLocationIsTurnedOff() = runBlocking(Dispatchers.Main) {
        val manager = SharedGnssStatusManager(
            instrumentation.targetContext, this, Application.prefs
        )
        val updates = launch { manager.statusFlow().collect { } }
        // Lets the status flow register its callback and receiver
        delay(1_000)

        // An emulator has no real fix: set the state that a fix leaves
        val field = SharedGnssStatusManager::class.java.getDeclaredField("_fixState")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val state = field.get(manager) as MutableStateFlow<FixState>
        state.value = FixState.Acquired

        turnLocation(on = false)
        val after = withTimeoutOrNull(TIMEOUT_MILLIS) {
            manager.fixState.first { it == FixState.NotAcquired }
        }
        assertEquals(FixState.NotAcquired, after)
        updates.cancel()
        // The shared flow runs in this scope and would keep it from ending
        coroutineContext.cancelChildren()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
