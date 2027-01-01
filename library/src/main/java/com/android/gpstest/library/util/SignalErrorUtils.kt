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
package com.android.gpstest.library.util

import android.os.Build
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.model.SignalErrorReport
import java.util.IdentityHashMap
import java.util.Locale

/**
 * Detects OEM / GNSS HAL signal reporting errors in [SatelliteStatus] snapshots against RINEX v4.01
 * observation-code tables (Tables 10–16) without modifying or hiding the raw values reported by
 * Android's [android.location.GnssStatus] API (#889).
 */
object SignalErrorUtils {

    private data class BandSpec(
        val label: String,
        val displayWithFreq: String,
        val validCodeTypes: Set<String>,
        /** True if multiple distinct civilian signals share this label on pre-API-37 devices */
        val multiSignalPreApi37: Boolean = false,
    )

    private val GPS_BANDS = listOf(
        BandSpec("L1", "L1 (1575.42 MHz)", setOf("C", "P", "W", "Y", "M", "N", "R"), multiSignalPreApi37 = true),
        BandSpec("L1C", "L1C (1575.42 MHz)", setOf("S", "L", "X")),
        BandSpec("L2", "L2 (1227.60 MHz)", setOf("C", "D", "S", "L", "X", "P", "W", "Y", "M", "N", "R"), multiSignalPreApi37 = true),
        BandSpec("L5", "L5 (1176.45 MHz)", setOf("I", "Q", "X")),
    )

    private val GLONASS_BANDS = listOf(
        BandSpec("L1", "G1/L1 (1598–1606 MHz)", setOf("C", "P"), multiSignalPreApi37 = true),
        BandSpec("G1a", "G1a (1600.995 MHz)", setOf("A", "B", "X")),
        BandSpec("L2", "G2/L2 (1242–1249 MHz)", setOf("C", "P"), multiSignalPreApi37 = true),
        BandSpec("L3", "L3 (1207.14 MHz)", setOf("I", "Q", "X")),
    )

    private val GALILEO_BANDS = listOf(
        BandSpec("E1", "E1 (1575.42 MHz)", setOf("A", "B", "C", "X", "Z")),
        BandSpec("E5a", "E5a (1176.45 MHz)", setOf("I", "Q", "X")),
        BandSpec("E5b", "E5b (1207.14 MHz)", setOf("I", "Q", "X")),
        BandSpec("E5", "E5 (1191.795 MHz)", setOf("I", "Q", "X")),
        BandSpec("E6", "E6 (1278.75 MHz)", setOf("A", "B", "C", "X", "Z")),
    )

    private val BEIDOU_BANDS = listOf(
        BandSpec("B1I", "B1I (1561.098 MHz)", setOf("I", "Q", "X")),
        BandSpec("B1C", "B1C/B1A (1575.42 MHz)", setOf("D", "P", "X", "S", "L", "Z"), multiSignalPreApi37 = true),
        BandSpec("B2a", "B2a (1176.45 MHz)", setOf("D", "P", "X")),
        BandSpec("B2b", "B2b/B2I (1207.14 MHz)", setOf("I", "Q", "X", "D", "P", "Z"), multiSignalPreApi37 = true),
        BandSpec("B3I", "B3I/B3A (1268.52 MHz)", setOf("I", "Q", "X", "D", "P", "Z"), multiSignalPreApi37 = true),
    )

    private val QZSS_BANDS = listOf(
        BandSpec("L1", "L1 (1575.42 MHz)", setOf("C", "E", "Z", "B"), multiSignalPreApi37 = true),
        BandSpec("L1C", "L1C (1575.42 MHz)", setOf("S", "L", "X")),
        BandSpec("L2", "L2 (1227.60 MHz)", setOf("S", "L", "X")),
        BandSpec("L5", "L5/L5S (1176.45 MHz)", setOf("I", "Q", "X", "D", "P", "Z"), multiSignalPreApi37 = true),
        BandSpec("L6", "L6 (1278.75 MHz)", setOf("S", "L", "X", "E", "Z"), multiSignalPreApi37 = true),
    )

    private val IRNSS_BANDS = listOf(
        BandSpec("L1", "L1 (1575.42 MHz)", setOf("D", "P", "X")),
        BandSpec("L5", "L5 (1176.45 MHz)", setOf("A", "B", "C", "X")),
        BandSpec("S", "S (2492.028 MHz)", setOf("A", "B", "C", "X")),
    )

    private val SBAS_BANDS = listOf(
        BandSpec("L1", "L1 (1575.42 MHz)", setOf("C")),
        BandSpec("L5", "L5 (1176.45 MHz)", setOf("I", "Q", "X")),
    )

    private fun bandsFor(status: SatelliteStatus): List<BandSpec> {
        return when (status.gnssType) {
            GnssType.NAVSTAR -> GPS_BANDS
            GnssType.GLONASS -> GLONASS_BANDS
            GnssType.GALILEO -> GALILEO_BANDS
            GnssType.BEIDOU -> BEIDOU_BANDS
            GnssType.QZSS -> QZSS_BANDS
            GnssType.IRNSS -> IRNSS_BANDS
            GnssType.SBAS -> if (isBdsbas(status.svid)) BEIDOU_BANDS else SBAS_BANDS
            GnssType.UNKNOWN -> emptyList()
        }
    }

    private fun isBdsbas(svid: Int): Boolean = svid == 130 || svid == 143 || svid == 144

    @JvmStatic
    @JvmOverloads
    fun detectErrors(
        statuses: List<SatelliteStatus>,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): SignalErrorReport {
        if (statuses.isEmpty()) {
            return SignalErrorReport.EMPTY
        }
        val codeTypeSupported = SatelliteUtils.isCodeTypeSupported(sdkInt)
        val byIdentity = IdentityHashMap<SatelliteStatus, MutableList<SignalError>>()

        // Group known-band signals by (satelliteKey, carrierLabel) to detect duplicate carrier bands
        val sameBandGroups = LinkedHashMap<String, MutableList<SatelliteStatus>>()

        for (status in statuses) {
            if (!status.hasCarrierFrequency) {
                continue
            }
            val label = CarrierFreqUtils.getCarrierFrequencyLabel(status, sdkInt)
            if (label == CarrierFreqUtils.CF_UNSUPPORTED) {
                continue
            }
            val mhz = MathUtils.toMhz(status.carrierFrequencyHz)
            if (label == CarrierFreqUtils.CF_UNKNOWN) {
                byIdentity.getOrPut(status) { ArrayList(2) }
                    .add(SignalError.UnknownCarrierFrequency(mhz))
                continue
            }

            // Known carrier band: check RINEX v4.01 codeType validity on API 37+
            val constellationBands = bandsFor(status)
            val bandSpec = constellationBands.firstOrNull { it.label == label }
            if (codeTypeSupported && status.hasCodeType) {
                val code = status.codeType?.trim().orEmpty()
                if (code.isNotEmpty() && code != "UNKNOWN" && bandSpec != null) {
                    if (!bandSpec.validCodeTypes.contains(code)) {
                        val expectedBands = constellationBands
                            .filter { it.validCodeTypes.contains(code) }
                            .map { it.displayWithFreq }
                        byIdentity.getOrPut(status) { ArrayList(2) }.add(
                            SignalError.CodeTypeFrequencyMismatch(
                                carrierLabel = label,
                                reportedFrequencyMhz = mhz,
                                reportedCodeType = code,
                                validCodeTypesForBand = bandSpec.validCodeTypes.sorted(),
                                expectedBandsForCodeType = expectedBands,
                            )
                        )
                    }
                }
            }

            val satBandKey = "${SatelliteUtils.createGnssSatelliteKey(status)}|$label"
            sameBandGroups.getOrPut(satBandKey) { ArrayList(2) }.add(status)
        }

        // Evaluate duplicate carrier labels on the same satellite
        for (group in sameBandGroups.values) {
            if (group.size <= 1) {
                continue
            }
            val first = group[0]
            val label = CarrierFreqUtils.getCarrierFrequencyLabel(first, sdkInt)
            val bandSpec = bandsFor(first).firstOrNull { it.label == label }
            if (!isDuplicateCarrierError(first, group, bandSpec, codeTypeSupported)) {
                continue
            }
            val summary = group.joinToString(", ") { s ->
                val freqStr = String.format(
                    Locale.US,
                    "%.3f MHz",
                    MathUtils.toMhz(s.carrierFrequencyHz),
                )
                if (codeTypeSupported && s.hasCodeType && !s.codeType.isNullOrBlank()) {
                    "$freqStr (code=${s.codeType})"
                } else {
                    freqStr
                }
            }
            val dupError = SignalError.DuplicateCarrierFrequency(
                carrierLabel = label,
                duplicateCount = group.size,
                siblingSignalsSummary = summary,
            )
            for (s in group) {
                byIdentity.getOrPut(s) { ArrayList(2) }.add(dupError)
            }
        }

        if (byIdentity.isEmpty()) {
            return SignalErrorReport.EMPTY
        }
        val immutableIdentity = IdentityHashMap<SatelliteStatus, List<SignalError>>(byIdentity.size)
        val byValue = HashMap<SatelliteStatus, List<SignalError>>(byIdentity.size)
        for ((k, v) in byIdentity) {
            val list = v.toList()
            immutableIdentity[k] = list
            byValue[k] = list
        }
        return SignalErrorReport(immutableIdentity, byValue)
    }

    private fun isDuplicateCarrierError(
        first: SatelliteStatus,
        group: List<SatelliteStatus>,
        bandSpec: BandSpec?,
        codeTypeSupported: Boolean,
    ): Boolean {
        // NavIC (IRNSS) has only one civilian SPS signal per frequency band (L1 at 1575.42 MHz,
        // L5 at 1176.45 MHz, S at 2492.028 MHz), so multiple same-band entries on one NavIC SVID
        // (such as two 1176.45 MHz L5 entries on ID 10, #889) always indicate a HAL reporting bug.
        if (first.gnssType == GnssType.IRNSS) {
            return true
        }
        if (!codeTypeSupported) {
            // Pre-API-37 GnssStatus lacks getCodeType(), so avoid false positives on bands where
            // multiple civilian signals genuinely share a center frequency (e.g., GPS L1 + L1C).
            return bandSpec != null && !bandSpec.multiSignalPreApi37
        }
        // On API 37+, distinct valid code types on a shared band (e.g., GPS L2P "W" + L2C "L")
        // are allowed, whereas missing/UNKNOWN/identical/invalid code types on the same band are errors.
        if (bandSpec == null) {
            return true
        }
        val validDistinctCodes = HashSet<String>(group.size)
        for (s in group) {
            val code = if (s.hasCodeType) s.codeType?.trim().orEmpty() else ""
            if (code.isEmpty() || code == "UNKNOWN" || !bandSpec.validCodeTypes.contains(code)) {
                return true
            }
            if (!validDistinctCodes.add(code)) {
                return true
            }
        }
        return false
    }
}
