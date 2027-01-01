/*
 * Copyright (C) 2021 Sean J. Barbeau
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

import android.annotation.SuppressLint
import android.location.GnssStatus
import android.location.Location
import android.os.Build
import androidx.annotation.DoNotInline
import androidx.annotation.RequiresApi
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.Satellite
import com.android.gpstest.library.model.SatelliteGroup
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNSUPPORTED
import com.android.gpstest.library.util.CarrierFreqUtils.getCarrierFrequencyLabel
import com.android.gpstest.library.util.CarrierFreqUtils.isPrimaryCarrier
import com.android.gpstest.library.util.SatelliteUtils.createGnssSatelliteKey
import java.util.Locale

internal interface GnssStatusReader {
    val satelliteCount: Int
    fun getSvid(index: Int): Int
    fun getConstellationType(index: Int): Int
    fun getCn0DbHz(index: Int): Float
    fun hasAlmanacData(index: Int): Boolean
    fun hasEphemerisData(index: Int): Boolean
    fun usedInFix(index: Int): Boolean
    fun getElevationDegrees(index: Int): Float
    fun getAzimuthDegrees(index: Int): Float
    fun hasCarrierFrequencyHz(index: Int): Boolean
    fun getCarrierFrequencyHz(index: Int): Float
    fun hasBasebandCn0DbHz(index: Int): Boolean
    fun getBasebandCn0DbHz(index: Int): Float
    fun hasCodeType(index: Int): Boolean
    fun getCodeType(index: Int): String
}

object SatelliteUtil {

    /**
     * Tranforms the Android [GnssStatus] object to a list of our [SatelliteStatus] model objects
     */
    @JvmStatic
    fun GnssStatus.toSatelliteStatus() : List<SatelliteStatus> {
        return toSatelliteStatus(PlatformGnssStatusReader(this), Build.VERSION.SDK_INT)
    }

    internal fun toSatelliteStatus(
        reader: GnssStatusReader,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): List<SatelliteStatus> {
        val satStatuses: MutableList<SatelliteStatus> = ArrayList()

        for (i in 0 until reader.satelliteCount) {
            val satStatus = SatelliteStatus(
                reader.getSvid(i),
                reader.getConstellationType(i).toGnssType(),
                reader.getCn0DbHz(i),
                reader.hasAlmanacData(i),
                reader.hasEphemerisData(i),
                reader.usedInFix(i),
                reader.getElevationDegrees(i),
                reader.getAzimuthDegrees(i)
            )
            if (SatelliteUtils.isCfSupported(sdkInt) && reader.hasCarrierFrequencyHz(i)) {
                satStatus.hasCarrierFrequency = true
                satStatus.carrierFrequencyHz = reader.getCarrierFrequencyHz(i).toDouble()
            }
            if (isBasebandCn0DbHzSupported(reader, i, sdkInt)) {
                satStatus.hasBasebandCn0DbHz = true
                satStatus.basebandCn0DbHz = reader.getBasebandCn0DbHz(i)
            }
            if (isCodeTypeSupported(reader, i, sdkInt)) {
                satStatus.hasCodeType = true
                satStatus.codeType = reader.getCodeType(i)
            }
            if (satStatus.gnssType == GnssType.SBAS) {
                satStatus.sbasType = satStatus.svid.toSbasType()
            }
            satStatuses.add(satStatus)
        }
        if (SatelliteUtils.isCodeTypeSupported(sdkInt)) {
            disambiguateIrnssSiblingCodeTypes(satStatuses)
        }
        return satStatuses
    }

    /**
     * On Android 17+ (API 37+), some GNSS HALs (e.g., MediaTek MT6686, #889) hardcode the legacy
     * 1176.45 MHz (L5) frequency for all NavIC (IRNSS) entries even when tracking both L5 and L1
     * from second-generation NVS satellites (such as NVS-01 / ID 10). Per ISRO NavIC L1 SPS ICD
     * v1.0 and RINEX 4.01 Table 16, code types "D" and "P" are exclusive to NavIC L1 and handled
     * directly in [CarrierFreqUtils.getIrnssCf], whereas "X" is used for NavIC L1 Data+Pilot
     * (civilian SPS) as well as L5/S Restricted Service (B+C). When the same NavIC SVID reports an
     * L5 signal ("A", "B", or "C") at ~1176.45 MHz alongside a sibling signal at ~1176.45 MHz with
     * codeType "X" (and does not already report an explicit L1 signal), mark the "X" signal as
     * NavIC L1 without mutating its raw [SatelliteStatus.carrierFrequencyHz] or
     * [SatelliteStatus.codeType].
     */
    private fun disambiguateIrnssSiblingCodeTypes(statuses: List<SatelliteStatus>) {
        val irnssSvidsWithL5Code = HashSet<Int>()
        val irnssSvidsWithExplicitL1 = HashSet<Int>()
        for (s in statuses) {
            if (s.gnssType != GnssType.IRNSS || !s.hasCarrierFrequency) {
                continue
            }
            val cfMhz = MathUtils.toMhz(s.carrierFrequencyHz)
            if (MathUtils.fuzzyEquals(cfMhz, 1575.42, CarrierFreqUtils.CF_TOLERANCE_MHZ)) {
                irnssSvidsWithExplicitL1.add(s.svid)
            } else if (s.hasCodeType &&
                MathUtils.fuzzyEquals(cfMhz, 1176.45, CarrierFreqUtils.CF_TOLERANCE_MHZ)
            ) {
                if (CarrierFreqUtils.isIrnssL1OnlyCodeType(s.codeType)) {
                    irnssSvidsWithExplicitL1.add(s.svid)
                } else if (isIrnssL5CodeType(s.codeType)) {
                    irnssSvidsWithL5Code.add(s.svid)
                }
            }
        }
        if (irnssSvidsWithL5Code.isEmpty()) {
            return
        }
        for (s in statuses) {
            if (s.gnssType == GnssType.IRNSS &&
                irnssSvidsWithL5Code.contains(s.svid) &&
                !irnssSvidsWithExplicitL1.contains(s.svid) &&
                s.hasCarrierFrequency &&
                s.hasCodeType &&
                "X" == s.codeType &&
                MathUtils.fuzzyEquals(
                    MathUtils.toMhz(s.carrierFrequencyHz),
                    1176.45,
                    CarrierFreqUtils.CF_TOLERANCE_MHZ
                )
            ) {
                s.isDisambiguatedIrnssL1 = true
                irnssSvidsWithExplicitL1.add(s.svid)
            }
        }
    }

    private fun isIrnssL5CodeType(codeType: String?): Boolean {
        return "A" == codeType || "B" == codeType || "C" == codeType
    }

    /**
     * Returns a map with the provided status list grouped into satellites
     * @return a [SatelliteGroup] with the provided status list grouped into satellites in a Map. The key
     * to the map is the combination of constellation and ID created using
     * [SatelliteUtils.createGnssSatelliteKey()]. Various other metadata is also included.
     */
    fun List<SatelliteStatus>.toSatelliteGroup(): SatelliteGroup {
        return toSatelliteGroup(Build.VERSION.SDK_INT)
    }

    internal fun List<SatelliteStatus>.toSatelliteGroup(sdkInt: Int): SatelliteGroup {
        val satellites: MutableMap<String, Satellite> = HashMap()
        var numSignalsUsed = 0
        var numSignalsInView = 0
        val satsUsed: MutableSet<String> = HashSet()
        val satsInView: MutableSet<String> = HashSet()
        val supportedGnss: MutableSet<GnssType> = HashSet()
        val supportedGnssCfs: MutableSet<String> = HashSet()
        val supportedSbas: MutableSet<SbasType> = HashSet()
        val supportedSbasCfs: MutableSet<String> = HashSet()
        val unknownCarrierStatuses: MutableMap<String, SatelliteStatus> = HashMap()
        val duplicateCarrierStatuses: MutableMap<String, SatelliteStatus> = HashMap()
        var isDualFrequencyPerSatInView = false
        var isDualFrequencyPerSatInUse = false
        var isNonPrimaryCarrierFreqInView = false
        var isNonPrimaryCarrierFreqInUse = false

        if (this.isEmpty()) {
            return SatelliteGroup(satellites, SatelliteMetadata())
        }
        for (s in this) {
            val key = createGnssSatelliteKey(s)
            if (s.usedInFix) {
                numSignalsUsed++
                satsUsed.add(key)
            }
            if (s.cn0DbHz != SatelliteStatus.NO_DATA) {
                numSignalsInView++
                satsInView.add(key)
            }

            // Save the supported GNSS or SBAS type
            if (s.gnssType != GnssType.UNKNOWN) {
                if (s.gnssType != GnssType.SBAS) {
                    supportedGnss.add(s.gnssType)
                } else {
                    if (s.sbasType != SbasType.UNKNOWN) {
                        supportedSbas.add(s.sbasType)
                    }
                }
            }

            // Get carrier label
            val carrierLabel = getCarrierFrequencyLabel(s, sdkInt)
            if (carrierLabel == CF_UNKNOWN) {
                unknownCarrierStatuses[SatelliteUtils.createGnssStatusKey(s, sdkInt)] = s
            }
            if (carrierLabel != CF_UNKNOWN && carrierLabel != CF_UNSUPPORTED) {
                // Save the supported GNSS or SBAS CF
                if (s.gnssType != GnssType.UNKNOWN) {
                    if (s.gnssType != GnssType.SBAS) {
                        supportedGnssCfs.add(carrierLabel)
                    } else {
                        if (s.sbasType != SbasType.UNKNOWN) {
                            supportedSbasCfs.add(carrierLabel)
                        }
                    }
                }
                // Check if this is a non-primary carrier frequency
                if (!isPrimaryCarrier(carrierLabel)) {
                    isNonPrimaryCarrierFreqInView = true
                    if (s.usedInFix) {
                        isNonPrimaryCarrierFreqInUse = true
                    }
                }
            }
            var satStatuses: MutableMap<String, SatelliteStatus>
            if (!satellites.containsKey(key)) {
                // Create new satellite and add signal
                satStatuses = HashMap()
                satStatuses[carrierLabel] = s
                val sat = Satellite(key, satStatuses)
                satellites[key] = sat
            } else {
                // Add signal to existing satellite
                val sat = satellites[key]
                satStatuses = sat!!.status as MutableMap<String, SatelliteStatus>
                if (!satStatuses.containsKey(carrierLabel)) {
                    // We found another frequency for this satellite
                    satStatuses[carrierLabel] = s
                    var frequenciesInUse = 0
                    var frequenciesInView = 0
                    for ((_, _, cn0DbHz, _, _, usedInFix) in satStatuses.values) {
                        if (usedInFix) {
                            frequenciesInUse++
                        }
                        if (cn0DbHz != SatelliteStatus.NO_DATA) {
                            frequenciesInView++
                        }
                    }
                    if (frequenciesInUse > 1) {
                        isDualFrequencyPerSatInUse = true
                    }
                    if (frequenciesInView > 1) {
                        isDualFrequencyPerSatInView = true
                    }
                } else {
                    // This shouldn't happen - we found a satellite signal with the same constellation, sat ID, and carrier frequency (including multiple "unknown" or "unsupported" frequencies) as an existing one
                    duplicateCarrierStatuses[SatelliteUtils.createGnssStatusKey(s, sdkInt)] = s
                }
            }
        }
        return SatelliteGroup(
            satellites,
            SatelliteMetadata(
                numSignalsInView,
                numSignalsUsed,
                this.size,
                satsInView.size,
                satsUsed.size,
                satellites.size,
                supportedGnss,
                supportedGnssCfs,
                supportedSbas,
                supportedSbasCfs,
                unknownCarrierStatuses,
                duplicateCarrierStatuses,
                isDualFrequencyPerSatInView,
                isDualFrequencyPerSatInUse,
                isNonPrimaryCarrierFreqInView,
                isNonPrimaryCarrierFreqInUse
            )
        )
    }

    /**
     * Formats [statuses] (such as [SatelliteMetadata.duplicateCarrierStatuses] or
     * [SatelliteMetadata.unknownCarrierStatuses]) into a sorted, locale-independent diagnostic
     * summary for Send Feedback reports (#889).
     */
    @JvmStatic
    fun formatCarrierFrequencyDiagnostics(
        statuses: Map<String, SatelliteStatus>,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): String {
        if (statuses.isEmpty()) {
            return ""
        }
        return statuses.entries
            .sortedBy { it.key }
            .joinToString(", ") { (key, status) ->
                val displayKey = IOUtils.replaceNavstar(key)
                val details = ArrayList<String>(2)
                if (status.hasCarrierFrequency) {
                    details.add(
                        String.format(
                            Locale.US,
                            "%.3f MHz",
                            MathUtils.toMhz(status.carrierFrequencyHz)
                        )
                    )
                }
                if (SatelliteUtils.isCodeTypeSupported(sdkInt) &&
                    status.hasCodeType &&
                    !status.codeType.isNullOrEmpty()
                ) {
                    details.add("code=${status.codeType}")
                }
                if (details.isEmpty()) {
                    displayKey
                } else {
                    "$displayKey (${details.joinToString(", ")})"
                }
            }
    }

    /**
     * Returns true if the speed accuracy is supported for this location, false if it does not
     *
     * @return true if the speed accuracy is supported for this location, false if it does not
     */
    fun Location.isSpeedAccuracySupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasSpeedAccuracy()
    }

    /**
     * Returns true if the bearing accuracy is supported for this location, false if it does not
     *
     * @return true if the bearing accuracy is supported for this location, false if it does not
     */
    fun Location.isBearingAccuracySupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasBearingAccuracy()
    }

    /**
     * Returns true if the platform supports providing vertical accuracy values and this location
     * has vertical accuracy information, false if it does not
     *
     * @return true if the platform supports providing vertical accuracy values and this location
     * has vertical accuracy information, false if it does not
     */
    fun Location.isVerticalAccuracySupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasVerticalAccuracy()
    }

    /**
     * Returns true if the platform supports providing basebandCn0DbHz values and the status at the
     * provided [index] has basebandCn0DbHz information, false if it does not
     *
     * @return true if the platform supports providing basebandCn0DbHz values and the status at the
     * provided [index] has basebandCn0DbHz information, false if it does not
     */
    fun GnssStatus.isBasebandCn0DbHzSupported(index: Int): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Api30Impl.hasBasebandCn0DbHz(this, index)
    }

    /**
     * Returns true if the platform supports providing code type values (Android 17 / API 37+) and
     * the status at the provided [index] has code type information, false if it does not
     */
    fun GnssStatus.isCodeTypeSupported(index: Int): Boolean {
        return SatelliteUtils.isCodeTypeSupported() && Api37Impl.hasCodeType(this, index)
    }

    private fun isBasebandCn0DbHzSupported(
        reader: GnssStatusReader,
        index: Int,
        sdkInt: Int
    ): Boolean {
        return sdkInt >= Build.VERSION_CODES.R && reader.hasBasebandCn0DbHz(index)
    }

    private fun isCodeTypeSupported(
        reader: GnssStatusReader,
        index: Int,
        sdkInt: Int
    ): Boolean {
        return SatelliteUtils.isCodeTypeSupported(sdkInt) && reader.hasCodeType(index)
    }

    private class PlatformGnssStatusReader(private val status: GnssStatus) : GnssStatusReader {
        override val satelliteCount: Int
            get() = status.satelliteCount

        override fun getSvid(index: Int): Int = status.getSvid(index)
        override fun getConstellationType(index: Int): Int = status.getConstellationType(index)
        override fun getCn0DbHz(index: Int): Float = status.getCn0DbHz(index)
        override fun hasAlmanacData(index: Int): Boolean = status.hasAlmanacData(index)
        override fun hasEphemerisData(index: Int): Boolean = status.hasEphemerisData(index)
        override fun usedInFix(index: Int): Boolean = status.usedInFix(index)
        override fun getElevationDegrees(index: Int): Float = status.getElevationDegrees(index)
        override fun getAzimuthDegrees(index: Int): Float = status.getAzimuthDegrees(index)

        @RequiresApi(Build.VERSION_CODES.O)
        override fun hasCarrierFrequencyHz(index: Int): Boolean =
            Api26Impl.hasCarrierFrequencyHz(status, index)

        @RequiresApi(Build.VERSION_CODES.O)
        override fun getCarrierFrequencyHz(index: Int): Float =
            Api26Impl.getCarrierFrequencyHz(status, index)

        @RequiresApi(Build.VERSION_CODES.R)
        override fun hasBasebandCn0DbHz(index: Int): Boolean =
            Api30Impl.hasBasebandCn0DbHz(status, index)

        @RequiresApi(Build.VERSION_CODES.R)
        override fun getBasebandCn0DbHz(index: Int): Float =
            Api30Impl.getBasebandCn0DbHz(status, index)

        @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
        override fun hasCodeType(index: Int): Boolean =
            Api37Impl.hasCodeType(status, index)

        @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
        override fun getCodeType(index: Int): String =
            Api37Impl.getCodeType(status, index)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private object Api26Impl {
        @JvmStatic
        @DoNotInline
        fun hasCarrierFrequencyHz(status: GnssStatus, index: Int): Boolean =
            status.hasCarrierFrequencyHz(index)

        @JvmStatic
        @DoNotInline
        fun getCarrierFrequencyHz(status: GnssStatus, index: Int): Float =
            status.getCarrierFrequencyHz(index)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private object Api30Impl {
        @JvmStatic
        @DoNotInline
        fun hasBasebandCn0DbHz(status: GnssStatus, index: Int): Boolean =
            status.hasBasebandCn0DbHz(index)

        @JvmStatic
        @DoNotInline
        fun getBasebandCn0DbHz(status: GnssStatus, index: Int): Float =
            status.getBasebandCn0DbHz(index)
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private object Api37Impl {
        @JvmStatic
        @DoNotInline
        fun hasCodeType(status: GnssStatus, index: Int): Boolean =
            status.hasCodeType(index)

        @JvmStatic
        @DoNotInline
        fun getCodeType(status: GnssStatus, index: Int): String =
            status.getCodeType(index)
    }

    /**
     * Returns the Global Navigation Satellite System (GNSS) for a satellite given the GnssStatus
     * constellation type.  Note that getSbasConstellationType() should be used to get the particular
     * SBAS constellation type
     *
     * @return GnssType for the given GnssStatus constellation type
     */
    private fun Int.toGnssType(): GnssType {
        return when (this) {
            GnssStatus.CONSTELLATION_GPS -> GnssType.NAVSTAR
            GnssStatus.CONSTELLATION_GLONASS -> GnssType.GLONASS
            GnssStatus.CONSTELLATION_BEIDOU -> GnssType.BEIDOU
            GnssStatus.CONSTELLATION_QZSS -> GnssType.QZSS
            GnssStatus.CONSTELLATION_GALILEO -> GnssType.GALILEO
            GnssStatus.CONSTELLATION_IRNSS -> GnssType.IRNSS
            GnssStatus.CONSTELLATION_SBAS -> GnssType.SBAS
            GnssStatus.CONSTELLATION_UNKNOWN -> GnssType.UNKNOWN
            else -> GnssType.UNKNOWN
        }
    }

    /**
     * Returns the Android system GnssStatus.getConstellationType() for our GnssType enumeration
     * @return GnssStatus.getConstellationType() for a given GnssType
     */
    @SuppressLint("InlinedApi")
    fun GnssType.toGnssStatusConstellationType(): Int {
        return when (this) {
            GnssType.NAVSTAR -> GnssStatus.CONSTELLATION_GPS
            GnssType.GLONASS -> GnssStatus.CONSTELLATION_GLONASS
            GnssType.BEIDOU -> GnssStatus.CONSTELLATION_BEIDOU
            GnssType.QZSS -> GnssStatus.CONSTELLATION_QZSS
            GnssType.GALILEO -> GnssStatus.CONSTELLATION_GALILEO
            GnssType.IRNSS -> GnssStatus.CONSTELLATION_IRNSS
            GnssType.SBAS -> GnssStatus.CONSTELLATION_SBAS
            GnssType.UNKNOWN -> GnssStatus.CONSTELLATION_UNKNOWN
        }
    }

    /**
     * Returns the SBAS system of this PRN, or [SbasType.UNKNOWN] if it isn't assigned to one.
     *
     * From the "L1 C/A PRN Code Assignments", January 2026 edition, published at
     * https://www.gps.gov/technical/prn-codes. The list changes about once a year. PRNs that are
     * reserved or unallocated in it (126, 146, 149 and 151 to 157) are unknown.
     */
    @JvmStatic
    fun Int.toSbasType(): SbasType = when (this) {
        121, 123, 136, 150 -> SbasType.EGNOS
        131, 133, 135, 138 -> SbasType.WAAS
        127, 128, 132 -> SbasType.GAGAN
        129, 137, 139 -> SbasType.MSAS
        125, 140, 141 -> SbasType.SDCM
        // Also referred to as BDSBAS
        130, 143, 144 -> SbasType.SNAS
        122, 124 -> SbasType.SOUTHPAN
        134, 142 -> SbasType.KASS
        145 -> SbasType.PAK_SBAS
        120, 147 -> SbasType.ANGA
        148 -> SbasType.A_SBAS
        158 -> SbasType.UK_SBAS
        else -> SbasType.UNKNOWN
    }
}
