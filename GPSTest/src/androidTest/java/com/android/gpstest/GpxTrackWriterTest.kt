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
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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

    private val start = nextStart()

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

    /** How often each element is in the file, by its name without namespace; fails if it isn't complete */
    private fun elements(): Map<String, Int> {
        assertTrue("The file ends with </gpx>", isClosed())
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

    /** Android's XML parser doesn't complain about a file that ends too early */
    private fun isClosed() = context.contentResolver.openInputStream(writer.contentUri!!)!!.use {
        it.readBytes().toString(Charsets.UTF_8).trimEnd().endsWith("</gpx>")
    }

    @After
    fun deleteFile() {
        writer.contentUri?.let { context.contentResolver.delete(it, null, null) }
    }

    /** The file is complete after every write, so a track isn't lost if Android ends the app */
    @Test
    fun fileIsCompleteAfterEveryWrite() {
        assertTrue(writer.create(start))
        assertEquals(1, elements()["trk"])

        writer.append(listOf(point(0, newSegment = true), point(1)))
        assertEquals(2, elements()["trkpt"])
        assertEquals(1, elements()["trkseg"])

        writer.append(listOf(point(2), point(60, newSegment = true)))
        val all = elements()
        assertEquals(4, all["trkpt"])
        assertEquals(2, all["trkseg"])
        for (field in listOf("ele", "battery", "s")) assertEquals(field, 4, all[field])
        // One more in the metadata
        assertEquals(5, all["time"])
    }

    private fun writeHalf(channel: FileChannel, buffer: ByteBuffer) {
        buffer.limit(buffer.limit() / 2)
        channel.write(buffer)
    }

    @Test
    fun aFailedWriteLeavesTheFileAsItWas() {
        writer.create(start)
        writer.append(listOf(point(0, newSegment = true)))
        val write = writer.write
        writer.write = { channel, buffer ->
            writeHalf(channel, buffer)
            throw IOException("No space left")
        }
        assertThrows(IOException::class.java) { writer.append(listOf(point(1), point(2))) }
        assertEquals(1, elements()["trkpt"])

        // The next attempt continues from there
        writer.write = write
        writer.append(listOf(point(1), point(2)))
        assertEquals(3, elements()["trkpt"])
    }

    @Test
    fun anInterruptedWriteIsRepairedLater() {
        writer.create(start)
        writer.append(listOf(point(0, newSegment = true)))
        writer.write = { channel, buffer ->
            writeHalf(channel, buffer)
            // Not an Exception, so the writer can't clean up, as if Android had ended the app
            throw InterruptedWrite()
        }
        assertThrows(InterruptedWrite::class.java) { writer.append(listOf(point(1), point(2))) }
        assertFalse(isClosed())

        GpxTrackWriter.recover(context)
        assertTrue(isClosed())
        assertEquals(1, elements()["trkpt"])
    }

    private class InterruptedWrite : Error()

    private companion object {
        private var lastStart = 1_798_000_000_000

        /** A minute later for every test: the file is named by the second, and the tests are faster */
        fun nextStart(): Date {
            lastStart += 60_000
            return Date(lastStart)
        }
    }
}
