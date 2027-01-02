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
package com.android.gpstest.io

import android.os.SystemClock
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.data.TimeSource
import com.android.gpstest.library.model.DilutionOfPrecision
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.osnma.OsnmaMark
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.NmeaUtils

/**
 * GNSS context at the moment of a fix, attached to each GPX track point: the latest satellite
 * status, DOP and fix quality from NMEA, and the compass heading.
 */
data class GpxFixContext(
    val satellites: List<SatelliteStatus>,
    val dop: DilutionOfPrecision?,
    /** NMEA GGA fix quality (0 invalid, 1 GNSS, 2 DGNSS/SBAS, 3 PPS, 4/5 RTK, 6 estimated), or null */
    val ggaQuality: Int?,
    /** Age of the differential correction data in seconds, or null */
    val ageOfDgpsData: Double?,
    /** Differential reference station ID, or null */
    val dgpsId: Int?,
    /** Compass heading in degrees, or null */
    val heading: Double?,
    /** Altitude above mean sea level from NMEA GGA, or null */
    val mslAltitude: Double? = null,
    /** Geoid separation (geoid above WGS84 ellipsoid) from NMEA GGA, or null */
    val geoidSeparation: Double? = null,
    /** Battery charge in percent, or null if unknown */
    val batteryPercent: Int? = null,
    /** True if the battery is charging or full on power, null if unknown */
    val batteryCharging: Boolean? = null,
    /** OSNMA state, or null if OSNMA is turned off or hasn't seen Galileo data yet */
    val osnma: Osnma? = null,
    /** Air pressure in hPa, averaged since the previous fix, or null without a barometer */
    val pressureHpa: Float? = null
) {
    /**
     * Galileo OSNMA at the moment of the fix: [phase] is the engine state, [marks] the
     * authentication result per Galileo SVID, [timeNetwork] whether the reference time is
     * independent of the signal (network time) rather than the device clock.
     */
    data class Osnma(
        val phase: String,
        val marks: Map<Int, OsnmaMark>,
        val timeNetwork: Boolean
    )

    /** Distinct Galileo satellites used in the fix */
    val galileoUsed: Set<Int> by lazy {
        usedSignals.filter { it.gnssType == GnssType.GALILEO }.map { it.svid }.toSet()
    }

    /** Galileo satellites used in the fix whose navigation data OSNMA authenticated */
    val osnmaAuthenticated: Int by lazy {
        val m = osnma?.marks ?: return@lazy 0
        galileoUsed.count { m[it] == OsnmaMark.AUTHENTICATED }
    }

    /** Galileo satellites used in the fix with recently failed OSNMA tags */
    val osnmaFailed: Int by lazy {
        val m = osnma?.marks ?: return@lazy 0
        galileoUsed.count { m[it] == OsnmaMark.FAILED }
    }

    /** Signals used in the fix (one satellite can contribute several signals on different bands) */
    val usedSignals: List<SatelliteStatus> by lazy { satellites.filter { it.usedInFix } }

    /** Number of distinct satellites used in the fix */
    val satellitesUsed: Int by lazy { usedSignals.map { it.gnssType to it.svid }.toSet().size }

    /** True if an SBAS satellite (e.g. EGNOS) contributes to the fix */
    val sbasUsed: Boolean by lazy { usedSignals.any { it.gnssType == GnssType.SBAS } }

    /** Bands of the signals used in the fix, e.g. L1, L5, E1, E5a, sorted */
    val bandsUsed: List<String> by lazy {
        usedSignals.map { CarrierFreqUtils.getCarrierFrequencyLabel(it) }
            .filter { it != CarrierFreqUtils.CF_UNKNOWN && it != CarrierFreqUtils.CF_UNSUPPORTED }
            .toSortedSet()
            .toList()
    }

    /**
     * True if at least one satellite is used on two frequencies, e.g. L1 and L5. By the frequency,
     * not by the names in [bandsUsed]: L1, L1C and E1 are three names for 1575.42 MHz, so a fix
     * from GPS L1 and Galileo E1 isn't dual-frequency. The GLONASS channels of a band are less than
     * [SAME_BAND_HZ] apart.
     */
    val dualFrequency: Boolean by lazy {
        usedSignals.filter { it.hasCarrierFrequency }
            .groupBy { Triple(it.gnssType, it.sbasType, it.svid) }.values
            .any { signals ->
                signals.maxOf { it.carrierFrequencyHz } - signals.minOf { it.carrierFrequencyHz } > SAME_BAND_HZ
            }
    }

    /** Most common SBAS system among the used SBAS satellites, if any */
    val sbasSystem: SbasType? by lazy {
        usedSignals.filter { it.gnssType == GnssType.SBAS }
            .groupingBy { it.sbasType }.eachCount().maxByOrNull { it.value }?.key
    }

    companion object {
        /** Signals of a satellite closer than this are in the same band. E5a and E5b are 31 MHz apart */
        private const val SAME_BAND_HZ = 20e6

        val EMPTY = GpxFixContext(emptyList(), null, null, null, null, null)
    }
}

/**
 * Collects the inputs for [GpxFixContext] from the service's flows. NMEA-derived values older than
 * [MAX_NMEA_AGE_MS] are ignored so a stale GSA/GGA isn't attached to a later fix.
 */
class GpxFixContextCollector(
    /** Milliseconds since the start of the phone; replaced by the tests */
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    @Volatile
    private var satellites: List<SatelliteStatus> = emptyList()
    @Volatile
    private var dop: DilutionOfPrecision? = null
    @Volatile
    private var dopTime = 0L
    @Volatile
    private var gga: Gga? = null
    @Volatile
    private var ggaTime = 0L
    @Volatile
    private var heading: Double? = null
    @Volatile
    private var headingTime = 0L

    @Volatile
    private var osnma: GpxFixContext.Osnma? = null
    @Volatile
    private var batteryPercent: Int? = null
    @Volatile
    private var batteryCharging: Boolean? = null

    private data class Gga(
        val quality: Int?,
        val msl: Double?,
        val geoidSep: Double?,
        val age: Double?,
        val stationId: Int?
    )

    fun onSatellites(statuses: List<SatelliteStatus>) {
        satellites = statuses
    }

    fun onNmea(message: String) {
        if (message.startsWith("\$GNGSA") || message.startsWith("\$GPGSA")) {
            // With several constellations there is one GSA per system, all carrying the combined DOP
            val d = NmeaUtils.getDop(message) ?: return
            dop = d
            dopTime = clock()
        } else if (message.length > 6 && message.startsWith("GGA", 3) && message[0] == '$') {
            gga = parseGga(message) ?: return
            ggaTime = clock()
        }
    }

    fun onHeading(degrees: Double) {
        heading = degrees
        headingTime = clock()
    }

    /** Latest OSNMA state; null when OSNMA is turned off */
    fun onOsnma(state: OsnmaUiState) {
        val status = if (state.enabled) state.status else null
        osnma = status?.let {
            GpxFixContext.Osnma(
                it.phase.name,
                it.marks(),
                // Time checked against an independent source (TrustedTime or network time)
                state.timeSource != TimeSource.DEVICE_CLOCK
            )
        }
    }

    /** Latest battery state, from the system's battery broadcast */
    fun onBattery(percent: Int, charging: Boolean) {
        batteryPercent = percent
        batteryCharging = charging
    }

    private var pressureSum = 0.0
    private var pressureCount = 0
    private var pressure: Float? = null
    private var pressureTime = 0L

    /** A barometer reading in hPa; the readings between two fixes are averaged */
    fun onPressure(hPa: Float) {
        val now = clock()
        if (now - pressureTime > MAX_NMEA_AGE_MS) {
            // After a break, e.g. between two recordings: don't mix with the readings before it
            pressureSum = 0.0
            pressureCount = 0
        }
        pressureSum += hPa
        pressureCount++
        pressureTime = now
    }

    /** The average pressure since the last fix, or the last one, if the latest reading is recent */
    private fun takePressure(now: Long): Float? {
        if (pressureCount > 0) {
            pressure = (pressureSum / pressureCount).toFloat()
            pressureSum = 0.0
            pressureCount = 0
        }
        return if (now - pressureTime <= MAX_NMEA_AGE_MS) pressure else null
    }

    fun snapshot(): GpxFixContext {
        val now = clock()
        val g = if (now - ggaTime <= MAX_NMEA_AGE_MS) gga else null
        return GpxFixContext(
            satellites = satellites,
            dop = if (now - dopTime <= MAX_NMEA_AGE_MS) dop else null,
            ggaQuality = g?.quality,
            ageOfDgpsData = g?.age,
            dgpsId = g?.stationId,
            heading = if (now - headingTime <= MAX_NMEA_AGE_MS) heading else null,
            mslAltitude = g?.msl,
            geoidSeparation = g?.geoidSep,
            batteryPercent = batteryPercent,
            batteryCharging = batteryCharging,
            osnma = osnma,
            pressureHpa = takePressure(now)
        )
    }

    private fun parseGga(message: String): Gga? {
        // $xxGGA,time,lat,N,lon,E,quality,numSats,hdop,alt,M,geoidSep,M,ageOfDgps,stationId*cs
        val body = message.substringBefore('*')
        val t = body.split(',')
        if (t.size < 7) return null
        return Gga(
            quality = t.getOrNull(6)?.toIntOrNull(),
            msl = t.getOrNull(9)?.toDoubleOrNull(),
            geoidSep = t.getOrNull(11)?.toDoubleOrNull(),
            age = t.getOrNull(13)?.toDoubleOrNull(),
            stationId = t.getOrNull(14)?.toIntOrNull()
        )
    }

    companion object {
        private const val MAX_NMEA_AGE_MS = 3_000L
    }
}
