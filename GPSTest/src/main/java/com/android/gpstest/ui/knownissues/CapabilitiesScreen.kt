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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.android.gpstest.R
import com.android.gpstest.library.capabilities.SeenCapabilities
import com.android.gpstest.library.capabilities.SeenCapabilitiesTracker
import com.android.gpstest.library.data.KnownIssuesStore
import com.android.gpstest.library.model.GnssType
import java.text.DateFormat
import java.util.Date

private val Green = Color(0xFF2E7D32)
private val Amber = Color(0xFFB26A00)

private val greenText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) Green else Color(0xFF81C784)

private val amberText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) Amber else Color(0xFFFFB74D)

/**
 * Seen although Android declares it as not supported: the phone undersells itself. Blue, as it's
 * neither a problem (orange) nor the expected case (green)
 */
private val blueText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) Color(0xFF1565C0) else Color(0xFF64B5F6)

/** Gray for "not seen" and "not declared"; 70 % so it stays readable in both themes */
private val grayText: Color
    @Composable get() = MaterialTheme.colors.onSurface.copy(alpha = 0.7f)

/**
 * Section titles and links. The app's primary color (a dark indigo) is the same in the dark
 * theme, where it's hard to read on the dark background, so a light indigo there instead.
 */
private val accentText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) MaterialTheme.colors.primary else Color(0xFF9FA8DA)

/** Declared by Android: yes, no, or no flag for it ("–") */
private enum class Declared { YES, NO, NONE }

/**
 * The GNSS capabilities screen. Compares what Android declares
 * (LocationManager.getGnssCapabilities(), its flags and getGnssSignalTypes()) with what the phone
 * actually delivered ([SeenCapabilitiesTracker], kept per Android build): the declarations are
 * often wrong. Then the capabilities apps can't check, one row each. Shown by
 * KnownIssuesActivity, so GNSS keeps running while it's open and "seen" keeps filling in.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
fun CapabilitiesScreen(onOpenKnownIssues: () -> Unit) {
    val context = LocalContext.current
    // Also when the service hasn't started yet (the tracker loads what was seen earlier)
    // In its own preferences file, which isn't backed up (KnownIssuesStore.PREFS_FILE)
    remember { SeenCapabilitiesTracker.init(KnownIssuesStore.preferences(context)) }
    val seen: SeenCapabilities by SeenCapabilitiesTracker.state.collectAsState()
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

    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            Text(
                text = stringResource(R.string.capabilities_intro),
                fontSize = 14.sp,
                // Outside a card there's no content color from the theme: without this, the text
                // is black, unreadable in the dark theme
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier
                    .alpha(0.8f)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        item { DeviceCard(locationManager, seen) }
        item { Section(R.string.capabilities_section_compare) }
        item { CompareCard(caps, seen) }
        item { Section(R.string.capabilities_section_signals) }
        item { SignalsCard(caps, seen) }
        item { Section(R.string.capabilities_section_nav_by_band) }
        item { NavByBandCard(caps, seen) }
        item { Section(R.string.capabilities_section_declared_only) }
        item { DeclaredOnlyCard(caps) }
        item { LegendCard() }
        // The Known issues link on the left, "clear what was seen" on the right
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.capabilities_open_known_issues) + " ›",
                    fontSize = 14.sp,
                    color = accentText,
                    modifier = Modifier
                        .clickable { onOpenKnownIssues() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.capabilities_clear),
                    fontSize = 14.sp,
                    color = accentText,
                    modifier = Modifier
                        .clickable { SeenCapabilitiesTracker.clear() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.capabilities_footer),
                fontSize = 13.sp,
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier
                    .alpha(0.7f)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
            )
        }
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
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun DeviceCard(locationManager: LocationManager, seen: SeenCapabilities) {
    CardColumn {
        DeviceRow(R.string.known_issues_phone, "${Build.MANUFACTURER} ${Build.MODEL}")
        DeviceRow(
            R.string.known_issues_android,
            stringResource(R.string.known_issues_android_value, Build.VERSION.RELEASE, Build.ID)
        )
        val name = SeenCapabilities.hardwareName(locationManager.gnssHardwareModelName)
        val year = locationManager.gnssYearOfHardware
        DeviceRow(
            R.string.capabilities_hardware,
            listOfNotNull(name, year.takeIf { it > 0 }?.toString())
                .joinToString(" · ")
                .ifEmpty { stringResource(R.string.capabilities_unknown) }
        )
        if (seen.sinceMillis > 0) {
            DeviceRow(
                R.string.capabilities_seen_since,
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(seen.sinceMillis))
            )
        }
    }
}

@Composable
private fun DeviceRow(@StringRes label: Int, value: String) {
    Row(modifier = Modifier.padding(vertical = 1.dp)) {
        Text(
            text = stringResource(label),
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier.widthIn(min = 110.dp)
        )
        Text(text = value, fontSize = 14.sp)
    }
}

/** A table row: label (42 %), declared (18 %) and seen (rest) */
@Composable
private fun TableRow(
    label: String,
    declared: String,
    seen: String,
    declaredColor: Color = Color.Unspecified,
    seenColor: Color = Color.Unspecified,
    bold: Boolean = false,
    weights: List<Float> = DEFAULT_WEIGHTS
) = TableRow(label, declared, AnnotatedString(seen), declaredColor, seenColor, bold, weights)

/** Column widths of a table row: label, declared, seen */
private val DEFAULT_WEIGHTS = listOf(0.42f, 0.18f, 0.40f)

/** Navigation messages by band: the message names need the room more than the band */
private val NAV_BY_BAND_WEIGHTS = listOf(0.30f, 0.42f, 0.28f)

/** As above, with a seen cell in several colors (the signals) */
@Composable
private fun TableRow(
    label: String,
    declared: String,
    seen: AnnotatedString,
    declaredColor: Color = Color.Unspecified,
    seenColor: Color = Color.Unspecified,
    bold: Boolean = false,
    weights: List<Float> = DEFAULT_WEIGHTS
) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        // A gap after each column, so long labels don't run into the next one
        Text(label, fontSize = 13.sp, fontWeight = weight,
            modifier = Modifier.weight(weights[0]).padding(end = 8.dp))
        Text(declared, fontSize = 13.sp, fontWeight = weight, color = declaredColor,
            modifier = Modifier.weight(weights[1]).padding(end = 8.dp))
        Text(seen, fontSize = 13.sp, fontWeight = weight, color = seenColor,
            modifier = Modifier.weight(weights[2]))
    }
}

/**
 * One capability: what Android declares and whether it was seen. Seen: "✓ detail" in green; not
 * seen although declared: "! not seen" in amber (the phone may not deliver it, or the situation
 * didn't come up yet); otherwise "✗ not seen" in gray.
 */
@Composable
private fun CapabilityRow(@StringRes label: Int, declared: Declared, seen: Boolean, detail: String = "") {
    val declaredText = when (declared) {
        Declared.YES -> "✓"
        Declared.NO -> "✗"
        Declared.NONE -> "–"
    }
    val seenText: String
    val seenColor: Color
    when {
        // Seen although declared as not supported: blue
        seen && declared == Declared.NO -> {
            seenText = (if (detail.isEmpty()) "✓" else "✓ $detail") + " · " +
                    stringResource(R.string.capabilities_not_declared)
            seenColor = blueText
        }
        seen -> {
            seenText = if (detail.isEmpty()) "✓" else "✓ $detail"
            seenColor = greenText
        }
        declared == Declared.YES -> {
            seenText = "! " + stringResource(R.string.capabilities_not_seen)
            seenColor = amberText
        }
        else -> {
            seenText = "✗ " + stringResource(R.string.capabilities_not_seen)
            seenColor = grayText
        }
    }
    TableRow(
        stringResource(label),
        declaredText,
        seenText,
        declaredColor = when (declared) {
            Declared.YES -> greenText
            else -> grayText
        },
        seenColor = seenColor
    )
}

private fun declared(flag: Boolean) = if (flag) Declared.YES else Declared.NO

/** Declared vs. seen, for the capabilities an app can check */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun CompareCard(caps: GnssCapabilities, seen: SeenCapabilities) {
    val items = compareItems(LocalContext.current, caps, seen)
    CardColumn {
        TableRow(
            stringResource(R.string.capabilities_col_capability),
            stringResource(R.string.capabilities_col_declared),
            stringResource(R.string.capabilities_col_seen),
            bold = true
        )
        items.forEach { CapabilityRow(it.label, it.declared, it.seen, it.detail) }
    }
}

/** One row of "declared vs. seen" */
private data class CompareItem(
    @StringRes val label: Int,
    val declared: Declared,
    val seen: Boolean,
    /** Shown after the ✓ when seen, e.g. the navigation message types */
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
        CompareItem(R.string.capabilities_measurements, declared(caps.hasMeasurements()), seen.measurements),
        CompareItem(
            R.string.capabilities_nav_messages,
            declared(caps.hasNavigationMessages()),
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
            declared(caps.hasAntennaInfo()),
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
 * The signals (system and band) the chip declares (GnssCapabilities.getGnssSignalTypes()) next to
 * those it tracked. Declared bands not seen yet are marked in amber.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun SignalsCard(caps: GnssCapabilities, seen: SeenCapabilities) {
    val declared: Map<GnssType, Set<String>> = remember(caps) { declaredBands(caps) }
    val tracked: Map<GnssType, Set<String>> = trackedBands(seen)
    // The bands used in the fix at least once, e.g. GPS "L1 + L5"
    val inFix: Map<GnssType, Set<String>> = seen.signalsInFix
        .mapNotNull { SeenCapabilities.parseSignalKey(it) }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }
    val notSeen = stringResource(R.string.capabilities_not_seen)
    CardColumn {
        SignalRow(
            stringResource(R.string.capabilities_col_system),
            stringResource(R.string.capabilities_col_declared),
            AnnotatedString(stringResource(R.string.capabilities_col_seen)),
            stringResource(R.string.capabilities_col_in_fix),
            bold = true
        )
        val systems = SYSTEM_ORDER.filter { it in declared || it in tracked }
        if (systems.isEmpty()) {
            Text(stringResource(noSignalsText(caps)), fontSize = 13.sp, color = grayText)
        }
        val green = greenText
        val blue = blueText
        val amber = amberText
        val notDeclared = stringResource(R.string.capabilities_not_declared)
        val noneDeclared = declaredNone(caps)
        systems.forEach { system ->
            val d = declared[system].orEmpty()
            val t = tracked[system].orEmpty()
            // Declared and seen (green), seen but not declared (blue), declared not seen (orange)
            val parts = signalParts(d, t, notDeclared, notSeen)
            val seenText = buildAnnotatedString {
                if (parts.isEmpty()) append("–")
                parts.forEachIndexed { i, (text, kind) ->
                    if (i > 0) append(" · ")
                    val color = when (kind) {
                        SignalPart.SEEN -> green
                        SignalPart.NOT_DECLARED -> blue
                        SignalPart.NOT_SEEN -> amber
                    }
                    withStyle(SpanStyle(color = color)) { append(text) }
                }
            }
            SignalRow(
                stringResource(systemName(system)),
                d.sorted().joinToString(", ").ifEmpty { noneDeclared },
                seenText,
                // A comma, not "+": "+" means "seen, although not declared" in the legend
                inFix[system].orEmpty().sorted().joinToString(", ").ifEmpty { "–" }
            )
        }
    }
}

/**
 * The text for an empty signals table: the phone declares signals, but none that GPSTest can name
 * (system and band), or it declares none and none were seen yet
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun noSignalsText(caps: GnssCapabilities): Int =
    if (caps.gnssSignalTypes.isEmpty()) R.string.capabilities_no_signals
    else R.string.capabilities_signals_not_named

/**
 * What the Declared column shows for a system without declared bands: "✗" if the phone declares
 * signals at all (so it leaves this system out, e.g. SBAS on a Samsung S25 Ultra), "–" if it
 * declares none (getGnssSignalTypes() empty: then Android says nothing about any system). Decided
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

/** The bands tracked, by system */
private fun trackedBands(seen: SeenCapabilities): Map<GnssType, Set<String>> =
    seen.signals
        .mapNotNull { SeenCapabilities.parseSignalKey(it) }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }

/**
 * Navigation messages by band: for every band declared or tracked, the navigation message types
 * sent on it (SeenCapabilities.navTypesForBand) and whether the phone delivered them. Android
 * doesn't declare navigation messages per type, so there's no "declared" column. Bands without an
 * Android message type (e.g. Galileo E6) aren't listed.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun NavByBandCard(caps: GnssCapabilities, seen: SeenCapabilities) {
    val declared = remember(caps) { declaredBands(caps) }
    val tracked = trackedBands(seen)
    val notSeen = stringResource(R.string.capabilities_not_seen)
    CardColumn {
        TableRow(
            stringResource(R.string.capabilities_col_band),
            stringResource(R.string.capabilities_col_message),
            stringResource(R.string.capabilities_col_seen),
            bold = true,
            weights = NAV_BY_BAND_WEIGHTS
        )
        // No navigation message at all yet (e.g. a phone that doesn't deliver them): one line
        // instead of a row of "not seen" per message type
        if (seen.navTypes.isEmpty()) {
            Text(stringResource(R.string.capabilities_no_nav_messages), fontSize = 13.sp, color = grayText)
            return@CardColumn
        }
        var any = false
        SYSTEM_ORDER.forEach { system ->
            val bands = (declared[system].orEmpty() + tracked[system].orEmpty()).sorted()
            bands.forEach { band ->
                SeenCapabilities.navTypesForBand(system, band).forEachIndexed { i, type ->
                    any = true
                    val arrived = type in seen.navTypes
                    TableRow(
                        // The band only on its first message
                        if (i == 0) stringResource(systemName(system)) + " " + band else "",
                        SeenCapabilities.navTypeName(type),
                        if (arrived) "✓" else "✗ $notSeen",
                        seenColor = if (arrived) greenText else grayText,
                        weights = NAV_BY_BAND_WEIGHTS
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

/**
 * A row of the signals table: system (22 %), declared (24 %), seen (32 %, several colors) and the
 * bands used in the fix (rest)
 */
@Composable
private fun SignalRow(
    system: String,
    declared: String,
    seen: AnnotatedString,
    inFix: String,
    bold: Boolean = false
) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(system, fontSize = 13.sp, fontWeight = weight,
            modifier = Modifier.weight(0.22f).padding(end = 8.dp))
        Text(declared, fontSize = 13.sp, fontWeight = weight,
            modifier = Modifier.weight(0.24f).padding(end = 8.dp))
        Text(seen, fontSize = 13.sp, fontWeight = weight, color = grayText,
            modifier = Modifier.weight(0.32f).padding(end = 8.dp))
        Text(inFix, fontSize = 13.sp, fontWeight = weight,
            color = if (bold || inFix == "–") Color.Unspecified else greenText,
            modifier = Modifier.weight(0.22f))
    }
}

/** What the symbols and colors of the tables mean */
@Composable
private fun LegendCard() {
    CardColumn {
        Text(
            stringResource(R.string.capabilities_legend),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 2.dp)
        )
        LegendRow("✓", greenText, R.string.capabilities_legend_seen)
        LegendRow("+", blueText, R.string.capabilities_legend_seen_not_declared)
        LegendRow("!", amberText, R.string.capabilities_legend_declared_not_seen)
        LegendRow("✗", grayText, R.string.capabilities_legend_not_seen)
        LegendRow("–", grayText, R.string.capabilities_legend_no_flag)
    }
}

@Composable
private fun LegendRow(symbol: String, color: Color, @StringRes text: Int) {
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(
            symbol,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.widthIn(min = 24.dp)
        )
        Text(stringResource(text), fontSize = 13.sp)
    }
}

/** The capabilities apps can't check: one row each, with what Android declares */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun DeclaredOnlyCard(caps: GnssCapabilities) {
    val allRows = declaredOnlyItems(caps)
    CardColumn {
        DeclaredOnlyRow(
            stringResource(R.string.capabilities_col_capability),
            stringResource(R.string.capabilities_col_declared),
            Color.Unspecified,
            bold = true
        )
        allRows.forEach { (label, flag) ->
            DeclaredOnlyRow(
                stringResource(label),
                if (flag) "✓" else "✗",
                if (flag) greenText else grayText
            )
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
        val restart = restartAfterPowerModeChange(caps)
        if (restart != null) rows + (R.string.capabilities_restart_power to restart) else rows
    } else {
        rows
    }
}

/**
 * GnssCapabilities.hasGnssEngineRestartAfterPowerModeChange() (API 37), called by reflection
 * because GPSTest compiles against API 36. Null if the method can't be found or called.
 */
private fun restartAfterPowerModeChange(caps: GnssCapabilities): Boolean? = try {
    caps.javaClass.getMethod("hasGnssEngineRestartAfterPowerModeChange").invoke(caps) as? Boolean
} catch (e: ReflectiveOperationException) {
    null
}

/** A row of the declared-only table: two columns, the label taking the room of "seen" too */
@Composable
private fun DeclaredOnlyRow(label: String, declared: String, color: Color, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = weight,
            modifier = Modifier.weight(0.78f).padding(end = 8.dp))
        Text(declared, fontSize = 13.sp, fontWeight = weight, color = color,
            modifier = Modifier.weight(0.22f))
    }
}

/** The text in the seen column of a system's signals: green, blue and orange parts */
private enum class SignalPart { SEEN, NOT_DECLARED, NOT_SEEN }

/**
 * The parts of a system's "seen" signals: declared and seen, seen but not declared ("+"),
 * declared but not seen ("!"), for the screen and for sharing as text alike
 */
private fun signalParts(
    declared: Set<String>,
    tracked: Set<String>,
    notDeclared: String,
    notSeen: String
): List<Pair<String, SignalPart>> {
    val both = (tracked intersect declared).sorted()
    val extra = (tracked - declared).sorted()
    val missing = (declared - tracked).sorted()
    val parts = mutableListOf<Pair<String, SignalPart>>()
    if (both.isNotEmpty()) parts.add(both.joinToString(", ") to SignalPart.SEEN)
    if (extra.isNotEmpty()) parts.add("+ ${extra.joinToString(", ")} $notDeclared" to SignalPart.NOT_DECLARED)
    if (missing.isNotEmpty()) parts.add("! ${missing.joinToString(", ")} $notSeen" to SignalPart.NOT_SEEN)
    return parts
}

/**
 * The screen as text for the toolbar's share button (KnownIssuesActivity): reads the capabilities
 * and what was seen itself, so it works without the composable
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
fun capabilitiesShareText(context: Context): String {
    SeenCapabilitiesTracker.init(KnownIssuesStore.preferences(context))
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return capabilitiesText(
        context, locationManager, locationManager.gnssCapabilities, SeenCapabilitiesTracker.state.value
    )
}

/**
 * The whole screen as plain text, for the share button: to paste into an issue report or a forum
 * post instead of several screenshots. The same rows as on the screen, with the symbols of the
 * legend (which ends the text) instead of colors.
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
    val hardware = listOfNotNull(
        SeenCapabilities.hardwareName(locationManager.gnssHardwareModelName),
        locationManager.gnssYearOfHardware.takeIf { it > 0 }?.toString()
    ).joinToString(" · ").ifEmpty { s(R.string.capabilities_unknown) }
    appendLine("${s(R.string.capabilities_hardware)}: $hardware")
    if (seen.sinceMillis > 0) {
        appendLine(
            "${s(R.string.capabilities_seen_since)}: " +
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(Date(seen.sinceMillis))
        )
    }

    appendLine()
    appendLine("${s(R.string.capabilities_section_compare)} (${s(R.string.capabilities_col_declared)} / ${s(R.string.capabilities_col_seen)})")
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
    val trackedBands = trackedBands(seen)
    val inFix = seen.signalsInFix
        .mapNotNull { SeenCapabilities.parseSignalKey(it) }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }
    appendLine()
    appendLine(
        "${s(R.string.capabilities_section_signals)} (${s(R.string.capabilities_col_declared)} / " +
                "${s(R.string.capabilities_col_seen)} / ${s(R.string.capabilities_col_in_fix)})"
    )
    val systems = SYSTEM_ORDER.filter { it in declaredBands || it in trackedBands }
    if (systems.isEmpty()) appendLine(s(noSignalsText(caps)))
    systems.forEach { system ->
        val d = declaredBands[system].orEmpty()
        val t = trackedBands[system].orEmpty()
        val seenText = signalParts(d, t, notDeclared, notSeen)
            .joinToString(" · ") { it.first }.ifEmpty { "–" }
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
            else "${s(systemName(system))} $band: " + types.joinToString(", ") {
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

