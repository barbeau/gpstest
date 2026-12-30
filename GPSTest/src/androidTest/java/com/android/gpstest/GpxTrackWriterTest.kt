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

import android.location.Location
import android.location.LocationManager
import android.util.Xml
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.platform.app.InstrumentationRegistry
import com.android.gpstest.io.GpxFixContext
import com.android.gpstest.io.GpxTrackWriter
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import java.util.Date

/** Writes a real file: MediaStore from Android 10 on, the app's own folder before */
@RunWith(AndroidJUnit4ClassRunner::class)
class GpxTrackWriterTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val writer = GpxTrackWriter(context, includeSatellites = true)

    private val fix = GpxFixContext.EMPTY.copy(
        satellites = listOf(
            SatelliteStatus(5, GnssType.NAVSTAR, 38.2f, true, true, true, 45f, 120f)
        ),
        batteryPercent = 87,
        batteryCharging = false
    )

    /** Made up, in the middle of the Atlantic */
    private fun point(second: Int, newSegment: Boolean = false) = GpxTrackWriter.Point(
        Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 30.0 + second * 1e-5
            longitude = -40.0
            altitude = 12.4
            speed = 1.1f
            time = 1_798_000_000_000 + second * 1_000L
        },
        fix,
        newSegment
    )

    /** How often each element is in the file, by its name without namespace; fails if it isn't well-formed */
    private fun elements(): Map<String, Int> {
        val counts = HashMap<String, Int>()
        context.contentResolver.openInputStream(writer.contentUri!!)!!.use { stream ->
            val parser = Xml.newPullParser()
            parser.setInput(stream, "UTF-8")
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    counts[parser.name] = (counts[parser.name] ?: 0) + 1
                }
            }
        }
        return counts
    }

    @After
    fun deleteFile() {
        writer.contentUri?.let { context.contentResolver.delete(it, null, null) }
    }

    /** The file is complete after every write, so a track isn't lost if Android ends the app */
    @Test
    fun fileIsCompleteAfterEveryWrite() {
        assertTrue(writer.create(Date()))
        assertEquals(1, elements()["trk"])

        writer.append(listOf(point(0, newSegment = true), point(1)))
        assertEquals(2, elements()["trkpt"])
        assertEquals(1, elements()["trkseg"])

        writer.append(listOf(point(2), point(60, newSegment = true)))
        val all = elements()
        assertEquals(4, all["trkpt"])
        assertEquals(2, all["trkseg"])
        assertEquals(4, all.keys.count { it in setOf("ele", "time", "battery", "s") })
    }
}
