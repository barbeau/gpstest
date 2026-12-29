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
import android.location.GnssMeasurementsEvent
import android.location.GnssNavigationMessage
import android.location.GnssStatus
import android.os.Build
import androidx.core.content.edit
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.SatelliteUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the phone has actually delivered, for the GNSS capabilities
 * screen, which compares it with what Android declares (LocationManager.getGnssCapabilities()).
 * The declarations are often wrong, so "seen" is the more telling half.
 *
 * Kept per Android build (Build.FINGERPRINT), like the Known Android issues: a system update can
 * change what the GNSS driver delivers, so after one it starts again.
 */
data class SeenCapabilities(
    /** The Android build these were seen on */
    val build: String = "",
    /** When they started being collected for [build], System.currentTimeMillis() */
    val sinceMillis: Long = 0,
    /** Raw measurements arrived */
    val measurements: Boolean = false,
    /** GnssNavigationMessage types that arrived */
    val navTypes: Set<Int> = emptySet(),
    /** A measurement with a valid, nonzero accumulated delta range (carrier phase) */
    val adr: Boolean = false,
    /** Automatic gain control levels */
    val agc: Boolean = false,
    /** NMEA sentences */
    val nmea: Boolean = false,
    /** Signals seen in the satellite status, as [signalKey] ("NAVSTAR:L1") */
    val signals: Set<String> = emptySet(),
    /**
     * Of [signals], those the phone used in its fix at least once (as [signalKey]): tracked isn't
     * the same as used, e.g. a phone may track L5 but never use it
     */
    val signalsInFix: Set<String> = emptySet(),
    /**
     * Most GnssAntennaInfo entries received at once (0: none yet). Android gives one entry per
     * band, so this isn't the number of physical antennas and isn't shown; > 0 means antenna
     * info arrived. Tracked here, per build and cleared with the rest: the preferences upstream
     * GPSTest keeps for the device database (capability_key_num_antenna) are never reset
     */
    val antennaEntries: Int = 0,
    /** The bands of those antennas (CarrierFreqUtils labels, e.g. "L1", "L5") */
    val antennaBands: Set<String> = emptySet()
) {
    companion object {
        /** A signal as stored: system and band, e.g. "GALILEO:E5a" */
        fun signalKey(system: GnssType, band: String) = "${system.name}:$band"

        /**
         * The GnssNavigationMessage types sent on a band, for the "navigation messages by band"
         * section: what a phone tracking that band could deliver. Empty if Android has no type
         * for the band's messages (e.g. Galileo E6, BeiDou B2b and B3I).
         */
        fun navTypesForBand(system: GnssType, band: String): List<Int> = when (system to band) {
            GnssType.NAVSTAR to "L1" -> listOf(
                GnssNavigationMessage.TYPE_GPS_L1CA, GnssNavigationMessage.TYPE_GPS_CNAV2
            )
            GnssType.NAVSTAR to "L2" -> listOf(GnssNavigationMessage.TYPE_GPS_L2CNAV)
            GnssType.NAVSTAR to "L5" -> listOf(GnssNavigationMessage.TYPE_GPS_L5CNAV)
            GnssType.GLONASS to "L1" -> listOf(GnssNavigationMessage.TYPE_GLO_L1CA)
            // D1 from MEO/IGSO satellites, D2 from GEOs, both on B1I
            GnssType.BEIDOU to "B1I" -> listOf(
                GnssNavigationMessage.TYPE_BDS_D1, GnssNavigationMessage.TYPE_BDS_D2
            )
            GnssType.BEIDOU to "B1C" -> listOf(GnssNavigationMessage.TYPE_BDS_CNAV1)
            GnssType.BEIDOU to "B2a" -> listOf(GnssNavigationMessage.TYPE_BDS_CNAV2)
            // I/NAV is sent on E1 and E5b; Android doesn't say which band a page came from
            GnssType.GALILEO to "E1" -> listOf(GnssNavigationMessage.TYPE_GAL_I)
            GnssType.GALILEO to "E5b" -> listOf(GnssNavigationMessage.TYPE_GAL_I)
            GnssType.GALILEO to "E5a" -> listOf(GnssNavigationMessage.TYPE_GAL_F)
            GnssType.QZSS to "L1" -> listOf(GnssNavigationMessage.TYPE_QZS_L1CA)
            GnssType.IRNSS to "L5" -> listOf(
                GnssNavigationMessage.TYPE_IRN_L5CA, GnssNavigationMessage.TYPE_IRN_L5
            )
            GnssType.IRNSS to "L1" -> listOf(GnssNavigationMessage.TYPE_IRN_L1)
            GnssType.SBAS to "L1" -> listOf(GnssNavigationMessage.TYPE_SBS)
            else -> emptyList()
        }

        /**
         * The GNSS hardware name as LocationManager.getGnssHardwareModelName() gives it, readable:
         * some chips separate its parts with semicolons and end with one (Qualcomm, e.g.
         * "qcom;MPSS.DE.7.0-02170.5-PAKALA_GEN_PACK-1;"), so the parts are joined with ", ".
         * Null if there's no name.
         */
        fun hardwareName(raw: String?): String? =
            raw?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?.joinToString(", ")?.ifEmpty { null }

        /**
         * Short name of a GnssNavigationMessage type, as the signals are usually called (not
         * translated, like the band names elsewhere in the app). Unknown types as their number in
         * hex.
         */
        fun navTypeName(type: Int): String = when (type) {
            GnssNavigationMessage.TYPE_GPS_L1CA -> "GPS L1 C/A"
            GnssNavigationMessage.TYPE_GPS_L2CNAV -> "GPS L2 CNAV"
            GnssNavigationMessage.TYPE_GPS_L5CNAV -> "GPS L5 CNAV"
            GnssNavigationMessage.TYPE_GPS_CNAV2 -> "GPS CNAV-2"
            GnssNavigationMessage.TYPE_SBS -> "SBAS"
            GnssNavigationMessage.TYPE_GLO_L1CA -> "GLONASS L1 C/A"
            GnssNavigationMessage.TYPE_QZS_L1CA -> "QZSS L1 C/A"
            GnssNavigationMessage.TYPE_BDS_D1 -> "BeiDou D1"
            GnssNavigationMessage.TYPE_BDS_D2 -> "BeiDou D2"
            GnssNavigationMessage.TYPE_BDS_CNAV1 -> "BeiDou CNAV1"
            GnssNavigationMessage.TYPE_BDS_CNAV2 -> "BeiDou CNAV2"
            GnssNavigationMessage.TYPE_GAL_I -> "Galileo I/NAV"
            GnssNavigationMessage.TYPE_GAL_F -> "Galileo F/NAV"
            GnssNavigationMessage.TYPE_IRN_L5CA -> "IRNSS L5 C/A"
            // Both since Android 16
            GnssNavigationMessage.TYPE_IRN_L5 -> "IRNSS L5"
            GnssNavigationMessage.TYPE_IRN_L1 -> "IRNSS L1"
            else -> "0x%04X".format(type)
        }

        /** The system and band of a [signalKey], or null if it can't be read */
        fun parseSignalKey(key: String): Pair<GnssType, String>? {
            val parts = key.split(':', limit = 2)
            if (parts.size != 2) return null
            val system = GnssType.values().firstOrNull { it.name == parts[0] } ?: return null
            return system to parts[1]
        }

        /**
         * The band name of [mhz] in [system], with the labels the rest of GPSTest uses
         * (CarrierFreqUtils). One mapping for tracked ([seenBand]) and declared ([declaredSignal])
         * signals, so they compare: SBAS by frequency (L1 or L5 at the GPS frequencies, whatever
         * the system), as CarrierFreqUtils.getSbasCf() names SBAS bands per satellite instead
         * (e.g. B1C for the BeiDou SBAS GEO at 1575.42 MHz, nothing for GEOs it doesn't list).
         * Null if the band isn't known.
         */
        private fun bandOf(system: GnssType, mhz: Double): String? {
            val band = when (system) {
                GnssType.NAVSTAR, GnssType.SBAS -> CarrierFreqUtils.getNavstarCF(mhz)
                GnssType.GLONASS -> CarrierFreqUtils.getGlonassCf(mhz)
                GnssType.BEIDOU -> CarrierFreqUtils.getBeidoucCf(mhz)
                GnssType.QZSS -> CarrierFreqUtils.getQzssCf(mhz)
                GnssType.GALILEO -> CarrierFreqUtils.getGalileoCf(mhz)
                GnssType.IRNSS -> CarrierFreqUtils.getIrnssCf(mhz)
                else -> return null
            }
            return band.takeUnless {
                it == CarrierFreqUtils.CF_UNKNOWN || it == CarrierFreqUtils.CF_UNSUPPORTED
            }
        }

        /** The band of a tracked signal (see [bandOf]); null without a carrier frequency */
        fun seenBand(s: SatelliteStatus): String? =
            if (s.hasCarrierFrequency) bandOf(s.gnssType, s.carrierFrequencyHz / 1e6) else null

        /**
         * The band of a signal Android declares (GnssSignalType): its constellation
         * (GnssStatus.CONSTELLATION_*) and carrier frequency (see [bandOf]). Null if the band
         * isn't known.
         */
        fun declaredSignal(constellation: Int, carrierFrequencyHz: Double): Pair<GnssType, String>? {
            val system = when (constellation) {
                GnssStatus.CONSTELLATION_GPS -> GnssType.NAVSTAR
                GnssStatus.CONSTELLATION_GLONASS -> GnssType.GLONASS
                GnssStatus.CONSTELLATION_BEIDOU -> GnssType.BEIDOU
                GnssStatus.CONSTELLATION_QZSS -> GnssType.QZSS
                GnssStatus.CONSTELLATION_GALILEO -> GnssType.GALILEO
                GnssStatus.CONSTELLATION_IRNSS -> GnssType.IRNSS
                GnssStatus.CONSTELLATION_SBAS -> GnssType.SBAS
                else -> return null
            }
            val band = bandOf(system, carrierFrequencyHz / 1e6) ?: return null
            return system to band
        }
    }
}

/**
 * Collects [SeenCapabilities] from what the service receives, and keeps them in the preferences
 * [init] gets: KnownIssuesStore.preferences(), the file for what was observed on this phone, which
 * isn't backed up or moved to another phone. Called on the main thread (the service's flows);
 * [init] first.
 */
object SeenCapabilitiesTracker {

    private const val KEY_BUILD = "capabilities_seen_build"
    private const val KEY_SINCE = "capabilities_seen_since"
    private const val KEY_MEASUREMENTS = "capabilities_seen_measurements"
    private const val KEY_NAV_TYPES = "capabilities_seen_nav_types"
    private const val KEY_ADR = "capabilities_seen_adr"
    private const val KEY_AGC = "capabilities_seen_agc"
    private const val KEY_NMEA = "capabilities_seen_nmea"
    private const val KEY_SIGNALS = "capabilities_seen_signals"
    private const val KEY_SIGNALS_IN_FIX = "capabilities_seen_signals_in_fix"
    private const val KEY_ANTENNA_ENTRIES = "capabilities_seen_antenna_entries"
    private const val KEY_ANTENNA_BANDS = "capabilities_seen_antenna_bands"

    private var prefs: SharedPreferences? = null

    private val _state = MutableStateFlow(SeenCapabilities())
    val state: StateFlow<SeenCapabilities> = _state

    /**
     * Loads what was seen on this Android build; after a system update, starts again (and saves
     * that right away). Safe to call more than once.
     */
    fun init(prefs: SharedPreferences) {
        if (this.prefs != null) return
        this.prefs = prefs
        val build = Build.FINGERPRINT ?: ""
        val stored = SeenCapabilities(
            build = prefs.getString(KEY_BUILD, "") ?: "",
            sinceMillis = prefs.getLong(KEY_SINCE, 0),
            measurements = prefs.getBoolean(KEY_MEASUREMENTS, false),
            navTypes = prefs.getStringSet(KEY_NAV_TYPES, emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet(),
            adr = prefs.getBoolean(KEY_ADR, false),
            agc = prefs.getBoolean(KEY_AGC, false),
            nmea = prefs.getBoolean(KEY_NMEA, false),
            signals = prefs.getStringSet(KEY_SIGNALS, emptySet())?.toSet() ?: emptySet(),
            signalsInFix = prefs.getStringSet(KEY_SIGNALS_IN_FIX, emptySet())?.toSet() ?: emptySet(),
            antennaEntries = prefs.getInt(KEY_ANTENNA_ENTRIES, 0),
            antennaBands = prefs.getStringSet(KEY_ANTENNA_BANDS, emptySet())?.toSet() ?: emptySet()
        )
        if (stored.build == build) {
            _state.value = stored
        } else {
            update(SeenCapabilities(build = build, sinceMillis = System.currentTimeMillis()))
        }
    }

    /** Raw measurements: whether they arrive, and what they contain */
    fun onMeasurements(event: GnssMeasurementsEvent) {
        val old = _state.value
        val measurements = event.measurements
        update(
            old.copy(
                measurements = old.measurements || measurements.isNotEmpty(),
                // Valid and not 0 m, as some drivers set the valid flag on empty values: the same
                // check as for the device database
                adr = old.adr || measurements.any { SatelliteUtils.isCarrierPhaseSupported(it) },
                // Since Android 13 in the event (GnssAutomaticGainControl); before, per
                // measurement, which some drivers still fill
                agc = old.agc ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                event.gnssAutomaticGainControls.isNotEmpty()) ||
                        // Per measurement only from Android 8 (API 26) on
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                @Suppress("DEPRECATION") measurements.any { it.hasAutomaticGainControlLevelDb() })
                // Satellite PVT and correlation vectors in a measurement are system APIs apps
                // can't read, so those two are only on the screen as declared
            )
        )
    }

    fun onNavigationMessage(message: GnssNavigationMessage) {
        val old = _state.value
        if (message.type in old.navTypes) return
        update(old.copy(navTypes = old.navTypes + message.type))
    }

    fun onNmea() {
        if (_state.value.nmea) return
        update(_state.value.copy(nmea = true))
    }

    /**
     * The satellite status: which signals (system and band) the phone tracks, and which of them it
     * uses in its fix (GnssStatus.usedInFix per signal)
     */
    fun onSatellites(satellites: List<SatelliteStatus>) {
        val old = _state.value
        val keyed = satellites.mapNotNull { s ->
            val band = SeenCapabilities.seenBand(s) ?: return@mapNotNull null
            SeenCapabilities.signalKey(s.gnssType, band) to s.usedInFix
        }
        val signals = keyed.map { it.first }
        val inFix = keyed.filter { it.second }.map { it.first }
        if (old.signals.containsAll(signals) && old.signalsInFix.containsAll(inFix)) return
        update(old.copy(signals = old.signals + signals, signalsInFix = old.signalsInFix + inFix))
    }

    /**
     * GnssAntennaInfo arrived: how many entries (one per band, see [SeenCapabilities.antennaEntries])
     * and their bands (the service converts them with CarrierFreqUtils, so this needs no
     * Android 11 API)
     */
    fun onAntennas(entries: Int, bands: Collection<String>) {
        val old = _state.value
        val new = old.copy(
            antennaEntries = maxOf(old.antennaEntries, entries),
            antennaBands = old.antennaBands + bands
        )
        if (new != old) update(new)
    }

    /** Publishes and saves [new] if it differs (most calls change nothing) */
    private fun update(new: SeenCapabilities) {
        if (new == _state.value && new.build.isNotEmpty()) return
        _state.value = new
        prefs?.edit {
            putString(KEY_BUILD, new.build)
            putLong(KEY_SINCE, new.sinceMillis)
            putBoolean(KEY_MEASUREMENTS, new.measurements)
            putStringSet(KEY_NAV_TYPES, new.navTypes.map { it.toString() }.toSet())
            putBoolean(KEY_ADR, new.adr)
            putBoolean(KEY_AGC, new.agc)
            putBoolean(KEY_NMEA, new.nmea)
            putStringSet(KEY_SIGNALS, new.signals)
            putStringSet(KEY_SIGNALS_IN_FIX, new.signalsInFix)
            putInt(KEY_ANTENNA_ENTRIES, new.antennaEntries)
            putStringSet(KEY_ANTENNA_BANDS, new.antennaBands)
        }
    }

    /** Forgets everything seen on this build (the screen's "Clear" button) */
    fun clear() {
        update(SeenCapabilities(build = Build.FINGERPRINT ?: "", sinceMillis = System.currentTimeMillis()))
    }
}
