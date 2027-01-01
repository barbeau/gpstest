/*
 * Copyright (C) 2026 The GPSTest contributors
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
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.android.gpstest.map.MapConstants
import com.android.gpstest.ui.MainActivity
import com.android.gpstest.ui.MapFragment
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

/** A rotation creates the map again. It has to stay where the user moved it. */
@RunWith(AndroidJUnit4::class)
class MapRotationTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        ).toTypedArray()
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun map(activity: MainActivity): MapView =
        activity.supportFragmentManager.findFragmentByTag(TAG)!!.requireView() as MapView

    @Test
    fun movedMapStaysAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = MapFragment().apply {
                    arguments = Bundle().apply {
                        putString(MapConstants.MODE, MapConstants.MODE_MAP)
                    }
                }
                activity.supportFragmentManager.beginTransaction()
                    .add(R.id.fragment_container, fragment, TAG).commitNow()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val map = map(activity)
                map.controller.setZoom(12.0)
                map.controller.setCenter(GeoPoint(45.0, 10.0))
                // Two fingers on the map: a gesture of the user
                twoFingers(map)
            }
            instrumentation.waitForIdleSync()

            scenario.recreate()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val map = map(activity)
                assertEquals(12.0, map.zoomLevelDouble, 0.01)
                assertEquals(45.0, map.mapCenter.latitude, 0.01)
                assertEquals(10.0, map.mapCenter.longitude, 0.01)
            }
        }
    }

    private fun twoFingers(map: MapView) {
        val now = SystemClock.uptimeMillis()
        val fingers = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i } }
        val places = Array(2) { i ->
            MotionEvent.PointerCoords().apply {
                x = map.width / 2f + i * 50
                y = map.height / 2f
                pressure = 1f
                size = 1f
            }
        }
        fun send(action: Int, count: Int) {
            val event = MotionEvent.obtain(
                now, now, action, count, fingers, places, 0, 0, 1f, 1f, 0, 0, 0, 0
            )
            map.dispatchTouchEvent(event)
            event.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 1)
        send(MotionEvent.ACTION_POINTER_DOWN or second, 2)
        send(MotionEvent.ACTION_CANCEL, 2)
    }

    private companion object {
        const val TAG = "map under test"
    }
}
