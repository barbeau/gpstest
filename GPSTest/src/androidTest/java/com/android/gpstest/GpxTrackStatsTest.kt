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
package com.android.gpstest

import android.location.Location
import android.location.LocationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.gpstest.io.GpxFixContext
import com.android.gpstest.io.GpxTrackStats
import com.android.gpstest.io.GpxTrackStatsAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** On a device, as Location doesn't work in unit tests */
@RunWith(AndroidJUnit4::class)
class GpxTrackStatsTest {

    private val start = 1_798_000_000_000
    private val track = GpxTrackStatsAccumulator("", "", null, start)

    /** Made up, in the middle of the Atlantic: [meters] to the north */
    private fun add(second: Int, meters: Double, elevation: Double? = 10.0, newSegment: Boolean = false) =
        track.add(
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 30.0 + meters / 110_852
                longitude = -40.0
                time = start + second * 1_000L
                speed = 5f
                accuracy = 3f
                if (elevation != null) altitude = elevation
            },
            GpxFixContext.EMPTY,
            newSegment
        )

    /** A gap counts for the distance, but not for the average speed while moving */
    @Test
    fun aGapDoesNotRaiseTheAverageSpeed() {
        for (s in 0..100) add(s, s * 5.0, newSegment = s == 0)
        for (s in 0..100) add(1_000 + s, 5_500 + s * 5.0, newSegment = s == 0)
        val stats = track.snapshot()
        assertEquals(6_000.0, stats.distanceMeters, 20.0)
        assertEquals(5.0, stats.averageMovingSpeed!!, 0.1)
        assertEquals(
            stats.averageMovingSpeed!!,
            GpxTrackStats.fromJson(stats.toJson()).averageMovingSpeed!!,
            1e-9
        )
    }

    @Test
    fun noElevationInTheLatestFix() {
        add(0, 0.0, elevation = 50.0, newSegment = true)
        add(1, 5.0, elevation = null)
        val stats = track.snapshot()
        assertNull(stats.currentElevation)
        assertEquals(50.0, stats.maxElevation!!, 0.001)
    }
}
