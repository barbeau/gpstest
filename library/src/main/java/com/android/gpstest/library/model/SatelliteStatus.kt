/*
 * Copyright (C) 2016 The Android Open Source Project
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
package com.android.gpstest.library.model

/**
 * Mirrors the GnssStatus class (https://developer.android.com/reference/android/location/GnssStatus),
 * but uses internal GnssType and SbasType values for GNSS and SBAS constellations
 */
data class SatelliteStatus @JvmOverloads constructor(
    val svid: Int,
    val gnssType: GnssType,
    var cn0DbHz: Float,
    val hasAlmanac: Boolean,
    val hasEphemeris: Boolean,
    val usedInFix: Boolean,
    var elevationDegrees: Float,
    var azimuthDegrees: Float,
    var sbasType: SbasType = SbasType.UNKNOWN,
    var hasCarrierFrequency: Boolean = false,
    var carrierFrequencyHz: Double = 0.0,
    var hasBasebandCn0DbHz: Boolean = false,
    var basebandCn0DbHz: Float = NO_DATA,
    var hasCodeType: Boolean = false,
    var codeType: String? = null,
) {
    /**
     * True when an Android 17+ (API 37+) GnssStatus snapshot reports a NavIC (IRNSS) signal with
     * a legacy 1176.45 MHz (L5) carrier frequency and RINEX 4.00 code type "X" (NavIC L1
     * Data+Pilot) alongside a sibling L5 signal ("A", "B", or "C") on the same SVID (#889). Kept
     * outside raw carrierFrequencyHz / codeType so CSV Status logs preserve unmodified HAL values.
     */
    var isDisambiguatedIrnssL1: Boolean = false

    companion object {
        const val NO_DATA = 0.0f
    }
}
