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
package com.android.gpstest.library.model

import java.util.IdentityHashMap

/**
 * Describes an OEM / GNSS HAL reporting anomaly detected on a [SatelliteStatus] entry from
 * [android.location.GnssStatus]. GPSTest intentionally displays the unmodified value returned by
 * the platform API and annotates the signal so developers and OEMs can inspect the exact API
 * output (#889).
 */
sealed class SignalError {

    /**
     * Android's `GnssStatus.getCarrierFrequencyHz()` reported a carrier frequency that does not
     * match any valid frequency band for the satellite's constellation in RINEX v4.01.
     */
    data class UnknownCarrierFrequency(
        val reportedFrequencyMhz: Double,
    ) : SignalError()

    /**
     * On Android 17+ (API 37+), `GnssStatus.getCodeType()` reported a RINEX v4.01 signal code type
     * that is not valid for the reported carrier frequency band of this constellation (for example,
     * NavIC L1 code type `"D"` or `"P"` reported with an L5 `1176.45 MHz` carrier frequency, #889).
     */
    data class CodeTypeFrequencyMismatch(
        val carrierLabel: String,
        val reportedFrequencyMhz: Double,
        val reportedCodeType: String,
        val validCodeTypesForBand: List<String>,
        val expectedBandsForCodeType: List<String>,
    ) : SignalError()

    /**
     * Multiple signals for the same satellite (`constellation + svid`) resolved to the same carrier
     * frequency band label when each tracked signal should report a distinct frequency or RINEX
     * code type (for example, two `"L5"` `1176.45 MHz` entries reported for NavIC ID 10 instead of
     * `L5` `1176.45 MHz` and `L1` `1575.42 MHz`, #889).
     */
    data class DuplicateCarrierFrequency(
        val carrierLabel: String,
        val duplicateCount: Int,
        val siblingSignalsSummary: String,
    ) : SignalError()
}

/**
 * Lookup result from [com.android.gpstest.library.util.SignalErrorUtils.detectErrors], mapping each
 * affected [SatelliteStatus] in a snapshot to its detected [SignalError]s (preserving instance
 * identity when duplicate rows have identical field values, with value-equality fallback).
 */
class SignalErrorReport internal constructor(
    private val byIdentity: IdentityHashMap<SatelliteStatus, List<SignalError>>,
    private val byValue: Map<SatelliteStatus, List<SignalError>>,
) {
    val hasErrors: Boolean
        get() = byIdentity.isNotEmpty()

    fun errorsFor(status: SatelliteStatus): List<SignalError> {
        return byIdentity[status] ?: byValue[status] ?: emptyList()
    }

    companion object {
        val EMPTY = SignalErrorReport(IdentityHashMap(), emptyMap())
    }
}
