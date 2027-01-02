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
package com.android.gpstest.io

import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a fix counts as dual-frequency in the GPX track and its statistics */
class GpxFixContextTest {

    private fun used(gnssType: GnssType, svid: Int, frequencyHz: Double, usedInFix: Boolean = true) =
        SatelliteStatus(svid, gnssType, 30f, true, true, usedInFix, 45f, 90f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = frequencyHz
        }

    private fun dualFrequency(vararg statuses: SatelliteStatus) =
        GpxFixContext(statuses.toList(), null, null, null, null, null).dualFrequency

    @Test
    fun gpsL1AndGalileoE1AreOneFrequency() {
        assertFalse(
            dualFrequency(
                used(GnssType.NAVSTAR, 3, 1575.42e6),
                used(GnssType.GALILEO, 11, 1575.42e6),
                used(GnssType.GLONASS, 5, 1602.5625e6)
            )
        )
    }

    @Test
    fun l1AndL1cOfOneSatelliteAreOneFrequency() {
        assertFalse(
            dualFrequency(
                used(GnssType.NAVSTAR, 3, 1575.42e6),
                used(GnssType.NAVSTAR, 3, 1575.42e6)
            )
        )
    }

    @Test
    fun aSatelliteOnL1AndL5IsDualFrequency() {
        assertTrue(
            dualFrequency(
                used(GnssType.NAVSTAR, 3, 1575.42e6),
                used(GnssType.NAVSTAR, 3, 1176.45e6)
            )
        )
    }

    @Test
    fun aSecondSignalThatIsNotUsedDoesNotCount() {
        assertFalse(
            dualFrequency(
                used(GnssType.NAVSTAR, 3, 1575.42e6),
                used(GnssType.NAVSTAR, 3, 1176.45e6, usedInFix = false)
            )
        )
    }

    @Test
    fun pressureIsAveragedAndGetsOld() {
        var now = 100_000L
        val collector = GpxFixContextCollector { now }
        collector.onPressure(1000f)
        now += 200
        collector.onPressure(1002f)
        assertEquals(1001f, collector.snapshot().pressureHpa!!, 0.001f)

        // The last reading waited for a fix, and is too old by then
        collector.onPressure(990f)
        now += 30_000
        assertNull(collector.snapshot().pressureHpa)

        // Not averaged with the readings before the break
        collector.onPressure(950f)
        now += 30_000
        collector.onPressure(1010f)
        assertEquals(1010f, collector.snapshot().pressureHpa!!, 0.001f)
    }
}
