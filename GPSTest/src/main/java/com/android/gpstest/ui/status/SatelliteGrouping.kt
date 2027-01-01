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
package com.android.gpstest.ui.status

import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.CarrierFreqUtils
import java.util.Locale

/**
 * Order of the satellites within a group of the grouped Status list. The index of each value
 * matches R.array.sort_sats_grouped and is what's saved in the preferences.
 */
enum class GroupedSortOrder {
    /** Satellite ID, ascending */
    ID,

    /** Strongest signal of the satellite first */
    SIGNAL_STRENGTH,

    /** Highest elevation first, satellites without an elevation last */
    ELEVATION,

    /** Satellites used in the fix first */
    USED_IN_FIX;

    companion object {
        fun fromIndex(index: Int): GroupedSortOrder = values().getOrElse(index) { ID }
    }
}

/** A satellite with all of its signals, ordered from the highest to the lowest carrier frequency */
class GroupedSatellite(
    val svid: Int,
    val gnssType: GnssType,
    val signals: List<SatelliteStatus>,
) {
    /** Identifies the satellite across updates, e.g. to remember which one shows its details */
    val key: String get() = gnssType.name + "_" + svid

    /** The first signal, used for the flag */
    val first: SatelliteStatus get() = signals.first()

    /**
     * The signal to take the elevation and azimuth from: the first one that has both, or at least
     * one of them, as some devices don't report them for every signal of a satellite
     */
    val position: SatelliteStatus
        get() = signals.firstOrNull { it.hasElevation && it.hasAzimuth }
            ?: signals.firstOrNull { it.hasElevation || it.hasAzimuth }
            ?: first

    /**
     * The usual satellite ID with a one-letter constellation prefix and two digits, e.g. "E06".
     * QZSS and SBAS use PRNs above 99 on Android, so these are plain numbers. So are GLONASS
     * satellites without a known slot, which Android reports with their frequency channel (-7 to
     * +6) plus 100 instead, so 93 to 106.
     */
    val id: String
        get() {
            val prefix = when (gnssType) {
                GnssType.NAVSTAR -> "G"
                GnssType.GLONASS -> if (svid >= GLONASS_MIN_CHANNEL) "" else "R"
                GnssType.GALILEO -> "E"
                GnssType.BEIDOU -> "C"
                GnssType.IRNSS -> "I"
                GnssType.QZSS, GnssType.SBAS, GnssType.UNKNOWN -> ""
            }
            if (prefix.isEmpty() || svid > 99) return svid.toString()
            return prefix + String.format(Locale.getDefault(), "%02d", svid)
        }

    val usedInFix: Boolean get() = signals.any { it.usedInFix }
    val hasAlmanac: Boolean get() = signals.any { it.hasAlmanac }
    val hasEphemeris: Boolean get() = signals.any { it.hasEphemeris }

    /** Strongest C/N0 of all signals, or NO_DATA if none is known */
    val maxCn0: Float
        get() = signals.map { it.cn0DbHz }
            .filter { it != SatelliteStatus.NO_DATA }
            .maxOrNull() ?: SatelliteStatus.NO_DATA

    /** "A", "E" and "U" for almanac, ephemeris and used in fix, combined over all signals */
    val aeu: String
        get() = (if (hasAlmanac) "A" else "") +
                (if (hasEphemeris) "E" else "") +
                (if (usedInFix) "U" else "")
}

private val SatelliteStatus.hasElevation: Boolean
    get() = elevationDegrees != SatelliteStatus.NO_DATA

private val SatelliteStatus.hasAzimuth: Boolean
    get() = azimuthDegrees != SatelliteStatus.NO_DATA

/** A constellation (GNSS) or SBAS system with its satellites */
class ConstellationGroup(
    val key: String,
    val gnssType: GnssType,
    val sbasType: SbasType,
    val satellites: List<GroupedSatellite>,
) {
    val numUsed: Int get() = satellites.count { it.usedInFix }

    /** Satellites with a signal (C/N0 above 0) */
    val numReceived: Int get() = satellites.count { it.maxCn0 > 0f }

    /**
     * Satellites that could be received here: those received, plus those the device lists above
     * the horizon (from the almanac) without a signal. Equals [numReceived] on devices that only
     * list satellites they receive. Buildings, trees or a car roof can block some of them.
     */
    val numAboveHorizon: Int
        get() = satellites.count { it.maxCn0 > 0f || it.position.elevationDegrees > 0f }

    /**
     * Average of each satellite's strongest C/N0 (in view, not only used in fix), or null if no
     * satellite has a C/N0. Using the strongest signal keeps weak secondary signals (e.g. L5 near the
     * noise floor) from pulling the average down.
     */
    val averageCn0: Float?
        get() = satellites.map { it.maxCn0 }
            .filter { it != SatelliteStatus.NO_DATA }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.toFloat()
    val representative: SatelliteStatus get() = satellites.first().first
}

/** The lowest number of a GLONASS satellite that's a frequency channel (-7), not a slot */
private const val GLONASS_MIN_CHANNEL = 93

/** Order of the constellation groups until the user changes it in the GNSS filter dialog */
val DEFAULT_GNSS_ORDER = listOf(
    GnssType.NAVSTAR,
    GnssType.GALILEO,
    GnssType.GLONASS,
    GnssType.BEIDOU,
    GnssType.QZSS,
    GnssType.IRNSS,
    GnssType.UNKNOWN,
    GnssType.SBAS,
)

/**
 * Parses the saved GNSS order (comma-separated [GnssType] names). Unknown names and duplicates are
 * ignored, and constellations missing from the saved order (e.g. added in a later version) are
 * appended in their default order, so the result always contains every [GnssType] once.
 */
fun parseGnssOrder(saved: String?): List<GnssType> {
    val order = LinkedHashSet<GnssType>()
    saved?.split(",")?.forEach { name ->
        GnssType.values().firstOrNull { it.name == name.trim() }?.let { order.add(it) }
    }
    order.addAll(DEFAULT_GNSS_ORDER)
    return order.toList()
}

fun formatGnssOrder(order: List<GnssType>): String = order.joinToString(",") { it.name }

/**
 * Splits the GNSS groups into those shown before and after the SBAS groups, so SBAS appears where
 * the user put it in [gnssOrder]
 */
fun splitAroundSbas(
    gnssGroups: List<ConstellationGroup>,
    gnssOrder: List<GnssType>
): Pair<List<ConstellationGroup>, List<ConstellationGroup>> {
    val sbasIndex = gnssOrder.indexOf(GnssType.SBAS)
    return gnssGroups.partition { gnssOrder.indexOf(it.gnssType) < sbasIndex }
}

/**
 * Groups the signals by constellation (or, for SBAS, by system) and by satellite.
 *
 * GNSS groups come in [gnssOrder] (by default GPS, Galileo, GLONASS, BeiDou, QZSS, IRNSS), SBAS
 * systems in the order of [SbasType]. Satellites within a group are ordered by [sortOrder], with the ID as tie
 * breaker. Signals of a satellite are ordered from the highest to the lowest carrier frequency
 * (e.g. L1 before L5).
 */
fun groupSatellites(
    satStatuses: List<SatelliteStatus>,
    isGnss: Boolean,
    sortOrder: GroupedSortOrder = GroupedSortOrder.ID,
    gnssOrder: List<GnssType> = DEFAULT_GNSS_ORDER,
): List<ConstellationGroup> {
    val byGroup = LinkedHashMap<String, MutableList<SatelliteStatus>>()
    satStatuses.forEach { status ->
        val key = if (isGnss) status.gnssType.name else "SBAS_" + status.sbasType.name
        byGroup.getOrPut(key) { mutableListOf() }.add(status)
    }
    val groups = byGroup.map { (key, statuses) ->
        val bySatellite = LinkedHashMap<Pair<GnssType, Int>, MutableList<SatelliteStatus>>()
        statuses.forEach {
            bySatellite.getOrPut(it.gnssType to it.svid) { mutableListOf() }.add(it)
        }
        val satellites = bySatellite.map { (id, signals) ->
            GroupedSatellite(
                svid = id.second,
                gnssType = id.first,
                signals = signals.sortedWith(
                    compareByDescending<SatelliteStatus> {
                        if (it.hasCarrierFrequency) it.carrierFrequencyHz else 0.0
                    }.thenBy {
                        CarrierFreqUtils.getCarrierFrequencyLabel(it)
                    }.thenBy {
                        if (it.hasCodeType) it.codeType.orEmpty() else ""
                    }
                )
            )
        }
        ConstellationGroup(
            key = key,
            gnssType = statuses.first().gnssType,
            sbasType = statuses.first().sbasType,
            satellites = satellites.sortedWith(comparatorFor(sortOrder))
        )
    }
    return if (isGnss) {
        groups.sortedBy { group ->
            gnssOrder.indexOf(group.gnssType).let { if (it < 0) Int.MAX_VALUE else it }
        }
    } else {
        groups.sortedBy { it.sbasType.ordinal }
    }
}

private fun comparatorFor(sortOrder: GroupedSortOrder): Comparator<GroupedSatellite> {
    val byId = compareBy<GroupedSatellite> { it.svid }
    return when (sortOrder) {
        GroupedSortOrder.ID -> byId
        // NO_DATA is 0, so satellites without a C/N0 end up last
        GroupedSortOrder.SIGNAL_STRENGTH ->
            compareByDescending<GroupedSatellite> { it.maxCn0 }.then(byId)
        GroupedSortOrder.ELEVATION ->
            compareByDescending<GroupedSatellite> {
                if (it.position.elevationDegrees == SatelliteStatus.NO_DATA) {
                    Float.NEGATIVE_INFINITY
                } else {
                    it.position.elevationDegrees
                }
            }.then(byId)
        GroupedSortOrder.USED_IN_FIX ->
            compareByDescending<GroupedSatellite> { it.usedInFix }.then(byId)
    }
}
