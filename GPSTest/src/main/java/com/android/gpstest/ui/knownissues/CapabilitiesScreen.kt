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
package com.android.gpstest.ui.knownissues

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.GnssCapabilities
import android.location.GnssNavigationMessage
import android.location.LocationManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.AlertDialog
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.android.gpstest.R
import com.android.gpstest.library.capabilities.SeenCapabilities
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.ui.components.Card
import com.android.gpstest.ui.components.dialogColor
import com.android.gpstest.ui.components.ChipColors
import com.android.gpstest.ui.components.ChipFlow
import com.android.gpstest.ui.components.StatusChip
import kotlinx.coroutines.flow.StateFlow
import java.text.DateFormat
import java.util.Date

/** Gray for "not seen yet" texts and details; 70 % so it stays readable in both themes */
private val grayText: Color
    @Composable get() = MaterialTheme.colors.onSurface.copy(alpha = 0.7f)

/** Declared by Android: yes, no, or no flag for it (no chip, "–" in the shared text) */
private enum class Declared { YES, NO, NONE }

/**
 * The GNSS capabilities screen. Compares what Android declares
 * (LocationManager.getGnssCapabilities(), its flags and getGnssSignalTypes()) with what the phone
 * actually delivered ([seenState], from SeenCapabilitiesTracker, kept per Android build): the
 * declarations are often wrong. Then the capabilities apps can't check, one row each. Shown by
 * KnownIssuesActivity, so GNSS keeps running while it's open and "seen" keeps filling in.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
fun CapabilitiesScreen(
    seenState: StateFlow<SeenCapabilities>,
    onClear: () -> Unit,
    onOpenKnownIssues: () -> Unit
) {
    val context = LocalContext.current
    val seen: SeenCapabilities by seenState.collectAsState()
    val locationManager = remember {
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }
    // Android can report the capabilities later or change them (e.g. after the GNSS HAL
    // restarts) and says so with ACTION_GNSS_CAPABILITIES_CHANGED: read them again then, so the
    // tables match what the share button (which reads them fresh) shares
    var caps: GnssCapabilities by remember { mutableStateOf(locationManager.gnssCapabilities) }
    DisposableEffect(locationManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                caps = locationManager.gnssCapabilities
            }
        }
        // A system broadcast, so the receiver needn't be exported
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(LocationManager.ACTION_GNSS_CAPABILITIES_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    // Here, not in the cards: a LazyColumn forgets what an item remembered once it's scrolled away
    val declared = remember(caps) { declaredBands(caps) }
    val tracked = remember(seen.signals) { bandsBySystem(seen.signals) }
    val inFix = remember(seen.signalsInFix) { bandsBySystem(seen.signalsInFix) }
    val compareRows = remember(caps, seen) { compareItems(context, caps, seen) }
    val declaredOnlyRows = remember(caps) { declaredOnlyItems(caps) }
    val hardware = remember { hardwareText(context, locationManager) }

    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            Text(
                text = stringResource(R.string.capabilities_intro),
                fontSize = 14.sp,
                // Outside a card there's no content color from the theme: without this, the text
                // is black, unreadable in the dark theme
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.8f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        item { DeviceCard(hardware, seen.sinceMillis) }
        item { Section(R.string.capabilities_section_compare) }
        item { CompareCard(compareRows) }
        item { Section(R.string.capabilities_section_signals) }
        item { SignalsCard(caps, declared, tracked, inFix) }
        item { Section(R.string.capabilities_section_nav_by_band) }
        item { NavByBandCard(caps, declared, tracked, seen.navTypes) }
        item { Section(R.string.capabilities_section_declared_only) }
        item { DeclaredOnlyCard(declaredOnlyRows) }
        // The Known issues link on the left, "clear what was seen" on the right
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpenKnownIssues, modifier = Modifier.touchTarget()) {
                    Text(
                        text = stringResource(R.string.capabilities_open_known_issues),
                        fontSize = 14.sp,
                        color = accentText
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                ClearButton(onClear)
            }
        }
        item {
            Text(
                text = stringResource(R.string.capabilities_footer),
                fontSize = 13.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
            )
        }
    }
}

/** At least 48 dp high: this Compose version's buttons are only 36 dp */
private fun Modifier.touchTarget() = heightIn(min = 48.dp)

/** "Clear what was seen", after asking: it may have taken weeks to see all of it */
@Composable
private fun ClearButton(onClear: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { asking = true }, modifier = Modifier.touchTarget()) {
        Text(text = stringResource(R.string.capabilities_clear), fontSize = 14.sp, color = accentText)
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            backgroundColor = dialogColor,
            title = { Text(stringResource(R.string.capabilities_clear_title)) },
            text = { Text(stringResource(R.string.capabilities_clear_message)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    onClear()
                }) {
                    Text(stringResource(R.string.capabilities_clear_confirm), color = accentText)
                }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) {
                    Text(stringResource(android.R.string.cancel), color = accentText)
                }
            }
        )
    }
}

@Composable
private fun Section(@StringRes title: Int) {
    Text(
        text = stringResource(title).uppercase(),
        fontSize = 12.sp,
        letterSpacing = 1.sp,
        color = accentText,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp)
    )
}

@Composable
private fun CardColumn(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { content() }
    }
}

/** Phone, Android build, GNSS hardware, and since when "seen" is collected on this build */
@Composable
private fun DeviceCard(hardware: String, sinceMillis: Long) {
    CardColumn {
        DeviceRow(R.string.known_issues_phone, "${Build.MANUFACTURER} ${Build.MODEL}")
        DeviceRow(
            R.string.known_issues_android,
            stringResource(R.string.known_issues_android_value, Build.VERSION.RELEASE, Build.ID)
        )
        DeviceRow(R.string.capabilities_hardware, hardware)
        if (sinceMillis > 0) {
            DeviceRow(R.string.capabilities_seen_since, remember(sinceMillis) { sinceText(sinceMillis) })
        }
    }
}

/** Name and year of the GNSS hardware */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun hardwareText(context: Context, locationManager: LocationManager): String =
    listOfNotNull(
        SeenCapabilities.hardwareName(locationManager.gnssHardwareModelName),
        locationManager.gnssYearOfHardware.takeIf { it > 0 }?.toString()
    ).joinToString(" · ").ifEmpty { context.getString(R.string.capabilities_unknown) }

private fun sinceText(sinceMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(sinceMillis))

/** A row with its chips, and the [detail] below them */
@Composable
private fun ChipRow(label: String, detail: String = "", chips: @Composable () -> Unit) {
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        // A gap after the label, so long ones don't run into the chips
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(0.42f).padding(end = 8.dp))
        Column(modifier = Modifier.weight(0.58f)) {
            ChipFlow(content = chips)
            if (detail.isNotEmpty()) {
                Text(detail, fontSize = 13.sp, color = grayText, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** What Android declares; no chip if it has no flag for it */
@Composable
private fun DeclaredChip(declared: Declared) {
    when (declared) {
        Declared.YES -> CapabilityChip(R.string.capabilities_declared, ChipColors.Green)
        Declared.NO -> CapabilityChip(R.string.capabilities_not_declared, ChipColors.Gray)
        Declared.NONE -> {}
    }
}

/**
 * Whether the phone delivered it. Blue if it did although Android declares it as not supported:
 * the phone undersells itself. Amber if it's declared but wasn't seen: the phone may not deliver
 * it, or the situation didn't come up yet.
 */
@Composable
private fun SeenChip(seen: Boolean, declared: Declared) {
    if (seen) {
        CapabilityChip(
            R.string.capabilities_seen,
            if (declared == Declared.NO) ChipColors.Blue else ChipColors.Green
        )
    } else {
        CapabilityChip(
            R.string.capabilities_not_seen,
            if (declared == Declared.YES) ChipColors.Amber else ChipColors.Gray
        )
    }
}

@Composable
private fun CapabilityChip(@StringRes text: Int, color: Color) =
    StatusChip(stringResource(text).uppercase(), color)

private fun yesOrNo(flag: Boolean) = if (flag) Declared.YES else Declared.NO

/** Declared vs. seen, for the capabilities an app can check */
@Composable
private fun CompareCard(items: List<CompareItem>) {
    CardColumn {
        items.forEach { item ->
            ChipRow(stringResource(item.label), if (item.seen) item.detail else "") {
                DeclaredChip(item.declared)
                SeenChip(item.seen, item.declared)
            }
        }
    }
}

/** One row of "declared vs. seen" */
private data class CompareItem(
    @StringRes val label: Int,
    val declared: Declared,
    val seen: Boolean,
    /** Shown when seen, e.g. the navigation message types */
    val detail: String = ""
)

/** The rows of "declared vs. seen", for the screen and for sharing as text alike */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun compareItems(context: Context, caps: GnssCapabilities, seen: SeenCapabilities): List<CompareItem> {
    // With SBAS, which has its own row too: it arrives the same way, and if it's the only type
    // this row would be seen without saying what
    val navNames = seen.navTypes
        .map { SeenCapabilities.navTypeName(it) }
        .sorted()
        .joinToString(" · ")
    // Antenna info as the tracker recorded it for this build (not the device-database
    // preferences, which are never reset)
    // Only the bands: Android gives one GnssAntennaInfo entry per band, not per physical
    // antenna, so a count would be misleading
    val antennaCfs = seen.antennaBands.sorted().joinToString(", ")
    return listOf(
        CompareItem(R.string.capabilities_measurements, yesOrNo(caps.hasMeasurements()), seen.measurements),
        CompareItem(
            R.string.capabilities_nav_messages,
            yesOrNo(caps.hasNavigationMessages()),
            seen.navTypes.isNotEmpty(),
            navNames
        ),
        CompareItem(
            R.string.capabilities_osnma,
            Declared.NONE,
            GnssNavigationMessage.TYPE_GAL_I in seen.navTypes,
            context.getString(R.string.capabilities_osnma_detail)
        ),
        CompareItem(
            R.string.capabilities_sbas_messages,
            Declared.NONE,
            GnssNavigationMessage.TYPE_SBS in seen.navTypes
        ),
        CompareItem(
            R.string.capabilities_adr,
            when (caps.hasAccumulatedDeltaRange()) {
                GnssCapabilities.CAPABILITY_SUPPORTED -> Declared.YES
                GnssCapabilities.CAPABILITY_UNSUPPORTED -> Declared.NO
                else -> Declared.NONE
            },
            seen.adr
        ),
        CompareItem(R.string.capabilities_agc, Declared.NONE, seen.agc),
        CompareItem(
            R.string.capabilities_antenna_info,
            yesOrNo(caps.hasAntennaInfo()),
            seen.antennaEntries > 0,
            antennaCfs
        ),
        CompareItem(R.string.capabilities_nmea, Declared.NONE, seen.nmea)
    )
}

/** The systems in the order the signals table lists them */
private val SYSTEM_ORDER = listOf(
    GnssType.NAVSTAR, GnssType.GALILEO, GnssType.GLONASS, GnssType.BEIDOU,
    GnssType.QZSS, GnssType.IRNSS, GnssType.SBAS
)

@StringRes
private fun systemName(type: GnssType): Int = when (type) {
    GnssType.NAVSTAR -> R.string.gps_content_description
    GnssType.GALILEO -> R.string.galileo_content_description
    GnssType.GLONASS -> R.string.glonass_content_description
    GnssType.BEIDOU -> R.string.beidou_content_description
    GnssType.QZSS -> R.string.qzss_content_description
    GnssType.IRNSS -> R.string.irnss_content_description
    GnssType.SBAS -> R.string.capabilities_sbas
    GnssType.UNKNOWN -> R.string.capabilities_unknown
}

/**
 * The signals: for every band (e.g. "GPS L5") whether the chip declares it
 * (GnssCapabilities.getGnssSignalTypes()), whether the phone tracked it, and whether it used it in
 * its fix at least once, e.g. a phone may track L5 but never use it.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun SignalsCard(
    caps: GnssCapabilities,
    declared: Map<GnssType, Set<String>>,
    tracked: Map<GnssType, Set<String>>,
    inFix: Map<GnssType, Set<String>>
) {
    // A phone that declares no signals at all says nothing about any band. Decided on the raw
    // list, not on the bands GPSTest could name: a phone that only declares signals GPSTest can't
    // map to a band still declares signals
    val declaresSignals = caps.gnssSignalTypes.isNotEmpty()
    CardColumn {
        if (declared.isEmpty() && tracked.isEmpty()) {
            Text(stringResource(noSignalsText(caps)), fontSize = 13.sp, color = grayText)
        }
        SYSTEM_ORDER.forEach { system ->
            val declaredHere = declared[system].orEmpty()
            val trackedHere = tracked[system].orEmpty()
            (declaredHere + trackedHere).sorted().forEach { band ->
                val isDeclared = if (declaresSignals) yesOrNo(band in declaredHere) else Declared.NONE
                val seen = band in trackedHere
                ChipRow(bandLabel(system, band)) {
                    DeclaredChip(isDeclared)
                    SeenChip(seen, isDeclared)
                    if (seen) {
                        if (band in inFix[system].orEmpty()) {
                            CapabilityChip(R.string.capabilities_in_fix, ChipColors.Green)
                        } else {
                            CapabilityChip(R.string.capabilities_not_in_fix, ChipColors.Gray)
                        }
                    }
                }
            }
        }
    }
}

/** System and band, e.g. "GPS L5" */
@Composable
private fun bandLabel(system: GnssType, band: String): String =
    stringResource(R.string.capabilities_system_band, stringResource(systemName(system)), band)

/**
 * The text for an empty signals table: the phone declares signals, but none that GPSTest can name
 * (system and band), or it declares none and none were seen yet
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun noSignalsText(caps: GnssCapabilities): Int =
    if (caps.gnssSignalTypes.isEmpty()) R.string.capabilities_no_signals
    else R.string.capabilities_signals_not_named

/**
 * What the shared text gives as declared for a system without declared bands: "✗" if the phone
 * declares signals at all (so it leaves this system out, e.g. SBAS on a Samsung S25 Ultra), "–" if
 * it declares none (getGnssSignalTypes() empty: then Android says nothing about any system). Decided
 * on the raw list, not on the bands GPSTest could name: a phone that only declares signals GPSTest
 * can't map to a band still declares signals.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun declaredNone(caps: GnssCapabilities): String =
    if (caps.gnssSignalTypes.isEmpty()) "–" else "✗"

/** The bands Android declares, by system (GnssCapabilities.getGnssSignalTypes()) */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun declaredBands(caps: GnssCapabilities): Map<GnssType, Set<String>> =
    caps.gnssSignalTypes
        .mapNotNull { SeenCapabilities.declaredSignal(it.constellationType, it.carrierFrequencyHz) }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }

/** The bands by system, from the [SeenCapabilities.signalKey]s the tracker keeps */
private fun bandsBySystem(signalKeys: Set<String>): Map<GnssType, Set<String>> =
    signalKeys
        .mapNotNull { SeenCapabilities.parseSignalKey(it) }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }

/**
 * Navigation messages by band: for every band declared or tracked, the navigation message types
 * sent on it (SeenCapabilities.navTypesForBand) and whether the phone delivered them. Android
 * doesn't declare navigation messages per type, so there's no "declared" chip. Bands without an
 * Android message type (e.g. Galileo E6) aren't listed.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun NavByBandCard(
    caps: GnssCapabilities,
    declared: Map<GnssType, Set<String>>,
    tracked: Map<GnssType, Set<String>>,
    navTypes: Set<Int>
) {
    CardColumn {
        // No navigation message at all yet (e.g. a phone that doesn't deliver them): one line
        // instead of a row of "not seen" per message type
        if (navTypes.isEmpty()) {
            Text(stringResource(R.string.capabilities_no_nav_messages), fontSize = 13.sp, color = grayText)
            return@CardColumn
        }
        var any = false
        SYSTEM_ORDER.forEach { system ->
            val bands = (declared[system].orEmpty() + tracked[system].orEmpty()).sorted()
            bands.forEach { band ->
                SeenCapabilities.navTypesForBand(system, band).forEachIndexed { i, type ->
                    any = true
                    NavRow(
                        // The band only on its first message
                        if (i == 0) bandLabel(system, band) else "",
                        SeenCapabilities.navTypeName(type),
                        type in navTypes
                    )
                }
            }
        }
        if (!any) {
            // No band with a message row: either no signals at all (same text as the signals
            // table), or only bands without an Android navigation message type (e.g. Galileo E6)
            val text = if (declared.isEmpty() && tracked.isEmpty()) noSignalsText(caps)
            else R.string.capabilities_no_nav_bands
            Text(stringResource(text), fontSize = 13.sp, color = grayText)
        }
    }
}

/** A band, one of its navigation messages, and whether it arrived */
@Composable
private fun NavRow(band: String, message: String, arrived: Boolean) {
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(band, fontSize = 13.sp, modifier = Modifier.weight(0.42f).padding(end = 8.dp))
        Text(message, fontSize = 13.sp, modifier = Modifier.weight(0.58f).padding(end = 8.dp))
        // At least as wide as "NOT SEEN", so the messages of all rows start at the same place. In sp,
        // so it grows with the font size; a longer translation takes the width it needs
        val chipWidth = with(LocalDensity.current) { 72.sp.toDp() }
        Box(modifier = Modifier.widthIn(min = chipWidth), contentAlignment = Alignment.TopEnd) {
            SeenChip(arrived, Declared.NONE)
        }
    }
}

/** The capabilities apps can't check: one row each, with what Android declares */
@Composable
private fun DeclaredOnlyCard(items: List<Pair<Int, Boolean>>) {
    CardColumn {
        items.forEach { (label, flag) ->
            Row(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    stringResource(label),
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                DeclaredChip(yesOrNo(flag))
            }
        }
    }
}

/**
 * The capabilities apps can't check, with what Android declares, for the screen and for "copy as
 * text" alike
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun declaredOnlyItems(caps: GnssCapabilities): List<Pair<Int, Boolean>> {
    val rows = listOf(
        // In the measurements, but only readable through system APIs, so apps can't check them
        R.string.capabilities_satellite_pvt to caps.hasSatellitePvt(),
        R.string.capabilities_correlation_vectors to caps.hasMeasurementCorrelationVectors(),
        R.string.capabilities_meas_corrections to caps.hasMeasurementCorrections(),
        R.string.capabilities_meas_corrections_los to caps.hasMeasurementCorrectionsLosSats(),
        R.string.capabilities_meas_corrections_epl to caps.hasMeasurementCorrectionsExcessPathLength(),
        R.string.capabilities_meas_corrections_plane to caps.hasMeasurementCorrectionsReflectingPlane(),
        R.string.capabilities_meas_corrections_driving to caps.hasMeasurementCorrectionsForDriving(),
        R.string.capabilities_low_power to caps.hasLowPowerMode(),
        R.string.capabilities_blocklist to caps.hasSatelliteBlocklist(),
        R.string.capabilities_msb to caps.hasMsb(),
        R.string.capabilities_msa to caps.hasMsa(),
        R.string.capabilities_scheduling to caps.hasScheduling(),
        R.string.capabilities_single_shot to caps.hasSingleShotFix(),
        R.string.capabilities_geofencing to caps.hasGeofencing(),
        R.string.capabilities_on_demand_time to caps.hasOnDemandTime(),
        R.string.capabilities_power_total to caps.hasPowerTotal(),
        R.string.capabilities_power_single_tracking to caps.hasPowerSinglebandTracking(),
        R.string.capabilities_power_multi_tracking to caps.hasPowerMultibandTracking(),
        R.string.capabilities_power_single_acquisition to caps.hasPowerSinglebandAcquisition(),
        R.string.capabilities_power_multi_acquisition to caps.hasPowerMultibandAcquisition(),
        R.string.capabilities_power_other to caps.hasPowerOtherModes()
    )
    // Only declared from Android 17 (API 37) on: left out before
    return if (Build.VERSION.SDK_INT >= 37) {
        rows + (R.string.capabilities_restart_power to caps.hasGnssEngineRestartAfterPowerModeChange())
    } else {
        rows
    }
}

/**
 * The "seen" bands of a system in the shared text: declared and seen, seen but not declared
 * ("+"), declared but not seen ("!")
 */
private fun signalsText(context: Context, declared: Set<String>, tracked: Set<String>): String {
    fun names(bands: Set<String>) = bands.sorted().joinToString(", ")
    val both = tracked intersect declared
    val extra = tracked - declared
    val missing = declared - tracked
    return listOfNotNull(
        names(both).ifEmpty { null },
        if (extra.isEmpty()) null
        else context.getString(R.string.capabilities_text_bands_not_declared, names(extra)),
        if (missing.isEmpty()) null
        else context.getString(R.string.capabilities_text_bands_not_seen, names(missing))
    ).joinToString(" · ").ifEmpty { "–" }
}

/**
 * The screen as text for the toolbar's share button (KnownIssuesActivity): reads the capabilities
 * itself, so it works without the composable
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
fun capabilitiesShareText(context: Context, seen: SeenCapabilities): String {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return capabilitiesText(context, locationManager, locationManager.gnssCapabilities, seen)
}

/**
 * The whole screen as plain text, for the share button: to paste into an issue report or a forum
 * post instead of several screenshots. The same as on the screen, but shorter: symbols instead of
 * chips (explained at the end), and the signals by system.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun capabilitiesText(
    context: Context,
    locationManager: LocationManager,
    caps: GnssCapabilities,
    seen: SeenCapabilities
): String = buildString {
    fun s(id: Int) = context.getString(id)
    val notSeen = s(R.string.capabilities_not_seen)
    val notDeclared = s(R.string.capabilities_not_declared)

    appendLine("${s(R.string.navdrawer_item_capabilities)} (GPSTest)")
    appendLine("${s(R.string.known_issues_phone)}: ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine(
        "${s(R.string.known_issues_android)}: " +
                context.getString(R.string.known_issues_android_value, Build.VERSION.RELEASE, Build.ID)
    )
    appendLine("${s(R.string.capabilities_hardware)}: ${hardwareText(context, locationManager)}")
    if (seen.sinceMillis > 0) {
        appendLine("${s(R.string.capabilities_seen_since)}: ${sinceText(seen.sinceMillis)}")
    }

    appendLine()
    appendLine("${s(R.string.capabilities_section_compare)} (${s(R.string.capabilities_declared)} / ${s(R.string.capabilities_seen)})")
    compareItems(context, caps, seen).forEach { item ->
        val declared = when (item.declared) {
            Declared.YES -> "✓"
            Declared.NO -> "✗"
            Declared.NONE -> "–"
        }
        val seenText = when {
            item.seen && item.declared == Declared.NO ->
                "+ " + listOf(item.detail, notDeclared).filter { it.isNotEmpty() }.joinToString(" · ")
            item.seen -> listOf("✓", item.detail).filter { it.isNotEmpty() }.joinToString(" ")
            item.declared == Declared.YES -> "! $notSeen"
            else -> "✗ $notSeen"
        }
        appendLine("${s(item.label)}: $declared / $seenText")
    }

    val declaredBands = declaredBands(caps)
    val trackedBands = bandsBySystem(seen.signals)
    val inFix = bandsBySystem(seen.signalsInFix)
    appendLine()
    appendLine(
        "${s(R.string.capabilities_section_signals)} (${s(R.string.capabilities_declared)} / " +
                "${s(R.string.capabilities_seen)} / ${s(R.string.capabilities_in_fix)})"
    )
    val systems = SYSTEM_ORDER.filter { it in declaredBands || it in trackedBands }
    if (systems.isEmpty()) appendLine(s(noSignalsText(caps)))
    systems.forEach { system ->
        val d = declaredBands[system].orEmpty()
        val t = trackedBands[system].orEmpty()
        val seenText = signalsText(context, d, t)
        appendLine(
            "${s(systemName(system))}: ${d.sorted().joinToString(", ").ifEmpty { declaredNone(caps) }} / $seenText / " +
                    inFix[system].orEmpty().sorted().joinToString(", ").ifEmpty { "–" }
        )
    }

    appendLine()
    appendLine(s(R.string.capabilities_section_nav_by_band))
    // Same rows as NavByBandCard, and the same texts when there are none
    val navRows = SYSTEM_ORDER.flatMap { system ->
        (declaredBands[system].orEmpty() + trackedBands[system].orEmpty()).sorted().mapNotNull { band ->
            val types = SeenCapabilities.navTypesForBand(system, band)
            if (types.isEmpty()) null
            else context.getString(R.string.capabilities_system_band, s(systemName(system)), band) +
                    ": " + types.joinToString(", ") {
                SeenCapabilities.navTypeName(it) + if (it in seen.navTypes) " ✓" else " ✗"
            }
        }
    }
    when {
        seen.navTypes.isEmpty() -> appendLine(s(R.string.capabilities_no_nav_messages))
        navRows.isNotEmpty() -> navRows.forEach { appendLine(it) }
        declaredBands.isEmpty() && trackedBands.isEmpty() -> appendLine(s(noSignalsText(caps)))
        else -> appendLine(s(R.string.capabilities_no_nav_bands))
    }
    appendLine()
    appendLine(s(R.string.capabilities_section_declared_only))
    declaredOnlyItems(caps).forEach { (label, flag) ->
        appendLine("${s(label)}: ${if (flag) "✓" else "✗"}")
    }

    appendLine()
    append(s(R.string.capabilities_copy_legend))
}

