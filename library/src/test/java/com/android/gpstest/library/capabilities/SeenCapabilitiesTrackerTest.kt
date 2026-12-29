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
package com.android.gpstest.library.capabilities

import android.content.SharedPreferences
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the tracker of the GNSS capabilities screen records, keeps and forgets */
class SeenCapabilitiesTrackerTest {

    private val prefs = FakePreferences()
    private var now = 1000L

    /** A tracker as after an app start on the Android build [build] */
    private fun start(build: String = "A") = SeenCapabilitiesTracker(prefs, build) { now }

    private fun sat(type: GnssType, mhz: Double?, usedInFix: Boolean = false) =
        SatelliteStatus(5, type, 30f, false, false, usedInFix, 45f, 180f).apply {
            hasCarrierFrequency = mhz != null
            carrierFrequencyHz = (mhz ?: 0.0) * 1e6
        }

    @Test
    fun keepsWhatWasSeen_onTheSameBuild() {
        start().apply {
            onNmea()
            onNavigationMessage(0x0601)
            onMeasurements(arrived = true, adr = true, agc = false)
            onSatellites(listOf(sat(GnssType.GALILEO, 1176.45, usedInFix = true)))
            onAntennas(2, listOf("L1", "L5"))
        }
        now = 5000
        val seen = start().state.value
        assertEquals("A", seen.build)
        assertEquals(1000L, seen.sinceMillis)
        assertTrue(seen.nmea && seen.measurements && seen.adr)
        assertFalse(seen.agc)
        assertEquals(setOf(0x0601), seen.navTypes)
        assertEquals(setOf("GALILEO:E5a"), seen.signals)
        assertEquals(setOf("GALILEO:E5a"), seen.signalsInFix)
        assertEquals(2, seen.antennaEntries)
        assertEquals(setOf("L1", "L5"), seen.antennaBands)
    }

    /** A system update can change what the driver delivers: starts again, and saves that */
    @Test
    fun startsAgain_onANewBuild() {
        start("A").onNmea()
        now = 5000
        assertEquals(SeenCapabilities(build = "B", sinceMillis = 5000), start("B").state.value)
        // Saved right away: the next start doesn't move "seen since"
        now = 9000
        assertEquals(5000L, start("B").state.value.sinceMillis)
    }

    @Test
    fun clear_forgetsEverythingOnThisBuild() {
        val tracker = start().apply { onNmea() }
        now = 5000
        tracker.clear()
        val empty = SeenCapabilities(build = "A", sinceMillis = 5000)
        assertEquals(empty, tracker.state.value)
        assertEquals(empty, start().state.value)
    }

    @Test
    fun measurements_addUp() {
        val tracker = start()
        // No measurements in the event
        tracker.onMeasurements(arrived = false, adr = false, agc = false)
        assertFalse(tracker.state.value.measurements)
        tracker.onMeasurements(arrived = true, adr = false, agc = true)
        assertTrue(tracker.state.value.agc)
        // Carrier phase only later, e.g. outdoors; AGC isn't lost by an event without it
        tracker.onMeasurements(arrived = true, adr = true, agc = false)
        val seen = tracker.state.value
        assertTrue(seen.measurements && seen.adr && seen.agc)
    }

    @Test
    fun satellites_signalsAndThoseInTheFix() {
        val tracker = start()
        tracker.onSatellites(
            listOf(
                sat(GnssType.NAVSTAR, 1575.42, usedInFix = true),
                sat(GnssType.NAVSTAR, 1176.45),
                // No band without a carrier frequency
                sat(GnssType.GLONASS, null, usedInFix = true)
            )
        )
        assertEquals(setOf("NAVSTAR:L1", "NAVSTAR:L5"), tracker.state.value.signals)
        assertEquals(setOf("NAVSTAR:L1"), tracker.state.value.signalsInFix)
        // Known signal, now used in the fix; nothing is dropped when it's out of view
        tracker.onSatellites(listOf(sat(GnssType.NAVSTAR, 1176.45, usedInFix = true)))
        assertEquals(setOf("NAVSTAR:L1", "NAVSTAR:L5"), tracker.state.value.signals)
        assertEquals(setOf("NAVSTAR:L1", "NAVSTAR:L5"), tracker.state.value.signalsInFix)
    }

    /** Runs every second: no new state and nothing saved if there's nothing new */
    @Test
    fun nothingNew_changesNothing() {
        val tracker = start()
        val satellites = listOf(sat(GnssType.NAVSTAR, 1575.42, usedInFix = true))
        fun receive() {
            tracker.onNmea()
            tracker.onNavigationMessage(0x0101)
            tracker.onMeasurements(arrived = true, adr = false, agc = true)
            tracker.onSatellites(satellites)
            tracker.onAntennas(1, listOf("L1"))
        }
        receive()
        val state = tracker.state.value
        val saves = prefs.saves
        receive()
        assertSame(state, tracker.state.value)
        assertEquals(saves, prefs.saves)
    }

    /** Preferences in memory */
    private class FakePreferences : SharedPreferences {
        private val values = HashMap<String, Any?>()

        /** How often something was saved */
        var saves = 0

        override fun getAll(): Map<String, *> = values
        override fun getString(key: String, default: String?) = values[key] as String? ?: default
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, default: Set<String>?) =
            values[key] as Set<String>? ?: default
        override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
        override fun getLong(key: String, default: Long) = values[key] as Long? ?: default
        override fun getFloat(key: String, default: Float) = values[key] as Float? ?: default
        override fun getBoolean(key: String, default: Boolean) = values[key] as Boolean? ?: default
        override fun contains(key: String) = key in values
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit

        override fun edit(): SharedPreferences.Editor = MemoryEditor()

        private inner class MemoryEditor : SharedPreferences.Editor {
            private val changes = HashMap<String, Any?>()

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                changes[key] = value
                return this
            }

            override fun putString(key: String, value: String?) = put(key, value)
            override fun putStringSet(key: String, value: Set<String>?) = put(key, value)
            override fun putInt(key: String, value: Int) = put(key, value)
            override fun putLong(key: String, value: Long) = put(key, value)
            override fun putFloat(key: String, value: Float) = put(key, value)
            override fun putBoolean(key: String, value: Boolean) = put(key, value)
            override fun remove(key: String) = put(key, null)
            override fun clear(): SharedPreferences.Editor {
                values.keys.forEach { changes[it] = null }
                return this
            }

            override fun commit(): Boolean {
                values.putAll(changes)
                saves++
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
