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
package com.android.gpstest.ui.status

import android.content.SharedPreferences
import android.location.Location
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.data.FixState
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.model.DilutionOfPrecision
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.osnma.OsnmaMark
import com.android.gpstest.ui.components.Card
import com.android.gpstest.library.ui.SignalInfoViewModel
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.FlagBitmapCache
import com.android.gpstest.library.util.MathUtils
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.library.util.PreferenceUtils.gnssFilter
import com.android.gpstest.library.util.SignalErrorUtils
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * @param closeDetails closes the open signal details of the grouped list with every value
 * @param visible false while another screen covers this one, so nothing needs to count up
 */
@Composable
fun StatusScreen(
    viewModel: SignalInfoViewModel,
    osnmaState: StateFlow<OsnmaUiState>,
    closeDetails: Flow<Unit> = emptyFlow(),
    visible: Boolean = true
) {
    //
    // Observe LiveData from ViewModel
    //
    val location: Location by viewModel.location.observeAsState(Location("default"))
    val ttff: String by viewModel.ttff.observeAsState("")
    val firstFixElapsedMillis: Long? by viewModel.firstFixElapsedMillis.observeAsState(null)
    // Changes of the C/N0 history, so open charts in the grouped list redraw on every update. Not
    // read here (no "by"), only by the open signal details: it changes every second, which would
    // recompose the whole screen
    val cn0HistoryVersion: State<Long> = viewModel.cn0HistoryVersion.observeAsState(0L)
    val altitudeMsl: Double by viewModel.altitudeMsl.observeAsState(Double.NaN)
    val dop: DilutionOfPrecision by viewModel.dop.observeAsState(DilutionOfPrecision(Double.NaN,Double.NaN,Double.NaN))
    val satelliteMetadata: SatelliteMetadata by viewModel.filteredSatelliteMetadata.observeAsState(
        SatelliteMetadata()
    )
    val fixState: FixState by viewModel.fixState.observeAsState(FixState.NotAcquired)
    val gnssStatuses: List<SatelliteStatus> by viewModel.filteredGnssStatuses.observeAsState(emptyList())
    val sbasStatuses: List<SatelliteStatus> by viewModel.filteredSbasStatuses.observeAsState(emptyList())
    val allStatuses: List<SatelliteStatus> by viewModel.allStatuses.observeAsState(emptyList())
    val osnma: OsnmaUiState by osnmaState.collectAsState()
    // Layout chosen in the sort dialog: the classic table (one row per signal) or the grouped list
    val classicList: Boolean by preferenceState(R.string.pref_key_classic_status_list) { p, key ->
        p.getBoolean(key, app.resources.getBoolean(R.bool.classic_status_list_default))
    }
    val groupedSortIndex: Int by preferenceState(R.string.pref_key_grouped_sat_sort) { p, key ->
        p.getInt(key, 0)
    }
    val savedGnssOrder: String? by preferenceState(R.string.pref_key_gnss_order) { p, key ->
        p.getString(key, null)
    }

    // Only for the grouped list; the classic table doesn't need them
    val sortOrder = GroupedSortOrder.fromIndex(groupedSortIndex)
    val gnssOrder = remember(savedGnssOrder) { parseGnssOrder(savedGnssOrder) }
    val gnssGroups = if (classicList) emptyList() else remember(gnssStatuses, sortOrder, gnssOrder) {
        groupSatellites(gnssStatuses, true, sortOrder, gnssOrder)
    }
    val sbasGroups = if (classicList) emptyList() else remember(sbasStatuses, sortOrder) {
        groupSatellites(sbasStatuses, false, sortOrder)
    }
    // SBAS appears where the user put it in the order of the GNSS filter dialog
    val (beforeSbas, afterSbas) = remember(gnssGroups, gnssOrder) {
        splitAroundSbas(gnssGroups, gnssOrder)
    }
    // Without GNSS satellites, a card says so. It stands where the first of them would be
    val sbasFirst = gnssOrder.firstOrNull() == GnssType.SBAS
    val osnmaMarks = osnma.status?.takeIf { osnma.enabled }?.marks() ?: emptyMap()
    val groupedListState = rememberGroupedListState(closeDetails)

    // A lazy column, so that the group headers of the grouped list can stay at the top while
    // scrolling
    BoxWithConstraints {
        val listWidth = maxWidth
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item(key = "location") {
                LocationCard(
                    location,
                    ttff,
                    altitudeMsl,
                    dop,
                    satelliteMetadata,
                    fixState,
                    firstFixElapsedMillis,
                    visible)
            }
            item(key = "osnma") {
                OsnmaCard(osnma)
            }
            if (gnssFilter(app, prefs).isNotEmpty()) {
                item(key = "filter") {
                    Filter(allStatuses.size, satelliteMetadata) { PreferenceUtils.clearGnssFilter(app, prefs) }
                }
            }
            if (classicList) {
                item(key = "classic") {
                    Column {
                        GnssStatusCard(gnssStatuses, osnmaMarks)
                        SbasStatusCard(sbasStatuses)
                    }
                }
            } else {
                val history = viewModel.cn0History
                groupedStatusItems(
                    beforeSbas, gnssGroups.isEmpty() && !sbasFirst, osnmaMarks, history, groupedListState,
                    cn0HistoryVersion, listWidth
                )
                groupedStatusItems(
                    sbasGroups, false, emptyMap(), history, groupedListState,
                    cn0HistoryVersion, listWidth
                )
                groupedStatusItems(
                    afterSbas, gnssGroups.isEmpty() && sbasFirst, osnmaMarks, history, groupedListState,
                    cn0HistoryVersion, listWidth
                )
            }
        }
        GroupedSignalErrorDialogHost(groupedListState)
    }
}

/** The value of a preference, updated when it changes (e.g. in Settings or the sort dialog) */
@Composable
internal fun <T> preferenceState(
    @StringRes keyId: Int,
    read: (SharedPreferences, String) -> T
): State<T> {
    val key = stringResource(keyId)
    val state = remember { mutableStateOf(read(prefs, key)) }
    DisposableEffect(key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, changedKey ->
            if (changedKey == key) state.value = read(p, key)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

@Composable
fun Filter(totalNumSignals: Int, satelliteMetadata: SatelliteMetadata, onClick: () -> Unit) {
    Row (
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(1.dp)
    ) {
        Text(
            text = stringResource(
                id = R.string.filter_signal_text,
                satelliteMetadata.numSignalsTotal,
                totalNumSignals
            ),
            fontSize = 13.sp,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colors.onBackground
        )
        Text(
            text = buildAnnotatedString {
                val string = stringResource(id = R.string.filter_showall)
                withStyle(
                    style = SpanStyle(
                        color = MaterialTheme.colors.primary,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(string)
                }
            },
            fontStyle = FontStyle.Italic,
            fontSize = 13.sp,
            modifier = Modifier
                .padding(start = 2.dp)
                .clickable {
                    onClick()
                }
        )
    }
}

@Composable
fun GnssStatusCard(
    satStatuses: List<SatelliteStatus>,
    osnmaMarks: Map<Int, OsnmaMark> = emptyMap()
) {
    StatusCard(satStatuses, true, osnmaMarks)
}

@Composable
fun SbasStatusCard(satStatuses: List<SatelliteStatus>) {
    StatusCard(satStatuses, false)
}

@Composable
fun StatusCard(
    satStatuses: List<SatelliteStatus>,
    isGnss: Boolean,
    osnmaMarks: Map<Int, OsnmaMark> = emptyMap(),
) {
    val modifier = Modifier
        .fillMaxWidth()
        .padding(5.dp)

    if (showList(isGnss, satStatuses)) {
        // Only scroll if we're showing satellites - we don't want "Not available" text to extend offscreen
        modifier.horizontalScroll(rememberScrollState())
    }

    val errorReport = remember(satStatuses) { SignalErrorUtils.detectErrors(satStatuses) }
    var selectedSignalError by remember { mutableStateOf<SelectedSignalError?>(null) }

    Card(
        modifier = modifier,
        elevation = 2.dp
    ) {
        if (showList(isGnss, satStatuses)) {
            Column {
                StatusRowHeader(isGnss)
                satStatuses.forEach {
                    val osnmaMark =
                        if (it.gnssType == GnssType.GALILEO) osnmaMarks[it.svid] else null
                    val errors = errorReport.errorsFor(it)
                    StatusRow(
                        satelliteStatus = it,
                        osnmaMark = osnmaMark,
                        signalErrors = errors,
                        onSignalErrorClick = { selected -> selectedSignalError = selected }
                    )
                }
                StatusRowFooter()
            }
        } else {
            NotAvailable(isGnss)
        }
    }
    selectedSignalError?.let { selected ->
        SignalErrorDialog(selected = selected, onDismiss = { selectedSignalError = null })
    }
}

private fun showList(isGnss: Boolean, satStatuses: List<SatelliteStatus>): Boolean {
    return isGnss ||
            (!isGnss && satStatuses.isNotEmpty())
}

private val CF_COLUMN_MIN_WIDTH = 44.dp

@Composable
fun StatusRow(
    satelliteStatus: SatelliteStatus,
    osnmaMark: OsnmaMark? = null,
    signalErrors: List<SignalError> = emptyList(),
    onSignalErrorClick: ((SelectedSignalError) -> Unit)? = null,
) {
    val hasError = signalErrors.isNotEmpty()
    val errorClickLabel = stringResource(R.string.signal_error_tap_for_details)
    val rowModifier = Modifier
        .fillMaxWidth()
        .wrapContentHeight()
        .let { base ->
            if (hasError && onSignalErrorClick != null) {
                base.clickable(
                    role = Role.Button,
                    onClickLabel = errorClickLabel,
                ) {
                    val rawLabel = CarrierFreqUtils.getCarrierFrequencyLabel(satelliteStatus)
                    val displayLabel = if (rawLabel != CarrierFreqUtils.CF_UNKNOWN) {
                        rawLabel
                    } else {
                        String.format(
                            Locale.getDefault(),
                            "%.3f",
                            MathUtils.toMhz(satelliteStatus.carrierFrequencyHz),
                        )
                    }
                    onSignalErrorClick(
                        SelectedSignalError(satelliteStatus, displayLabel, signalErrors)
                    )
                }
            } else {
                base
            }
        }
        .padding(start = 16.dp, end = 16.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val small = Modifier.defaultMinSize(minWidth = 36.dp)
        val cfCol = Modifier.defaultMinSize(minWidth = CF_COLUMN_MIN_WIDTH)
        val medium = Modifier.defaultMinSize(minWidth = dimensionResource(R.dimen.min_column_width_medium))
        val large = Modifier.defaultMinSize(minWidth = 50.dp)

        Svid(satelliteStatus, small)
        FlagWithOsnmaMark(satelliteStatus, osnmaMark, large)
        CarrierFrequency(satelliteStatus, cfCol, hasError = hasError)
        Cn0(satelliteStatus, medium)
        AEU(satelliteStatus, medium)
        Elevation(satelliteStatus, medium)
        Azimuth(satelliteStatus, medium)
    }
}

@Composable
fun Svid(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    StatusValue(satelliteStatus.svid.toString(), modifier = modifier)
}

/**
 * The flag, followed by the Galileo OSNMA seal if there is one. The flag (24 dp plus padding)
 * leaves room for the 12 dp seal within the column's minimum width, so the seal doesn't widen
 * the column or push the other columns to the right.
 */
@Composable
fun FlagWithOsnmaMark(
    satelliteStatus: SatelliteStatus,
    osnmaMark: OsnmaMark?,
    modifier: Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Flag(satelliteStatus, Modifier)
        OsnmaMarkIcon(osnmaMark)
    }
}

/**
 * Seal for Galileo satellites: green with a check mark if authenticated, red with an exclamation
 * mark if tags failed
 */
@Composable
fun OsnmaMarkIcon(mark: OsnmaMark?) {
    if (mark == null) return
    Image(
        painter = painterResource(
            if (mark == OsnmaMark.AUTHENTICATED) {
                R.drawable.ic_osnma_authenticated
            } else {
                R.drawable.ic_osnma_failed
            }
        ),
        contentDescription = stringResource(
            if (mark == OsnmaMark.AUTHENTICATED) {
                R.string.osnma_mark_authenticated
            } else {
                R.string.osnma_mark_failed
            }
        ),
        modifier = Modifier.size(12.dp)
    )
}

@Composable
fun Flag(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    when (satelliteStatus.gnssType) {
        GnssType.NAVSTAR -> {
            FlagImage(R.drawable.ic_flag_usa, R.string.gps_content_description, modifier)
        }
        GnssType.GLONASS -> {
            FlagImage(R.drawable.ic_flag_russia, R.string.glonass_content_description, modifier)
        }
        GnssType.QZSS -> {
            FlagImage(R.drawable.ic_flag_japan, R.string.qzss_content_description, modifier)
        }
        GnssType.BEIDOU -> {
            FlagImage(R.drawable.ic_flag_china, R.string.beidou_content_description, modifier)
        }
        GnssType.GALILEO -> {
            FlagImage(R.drawable.ic_flag_european_union, R.string.galileo_content_description, modifier)
        }
        GnssType.IRNSS -> {
            FlagImage(R.drawable.ic_flag_india, R.string.irnss_content_description, modifier)
        }
        GnssType.SBAS -> SbasFlag(satelliteStatus, modifier)
        GnssType.UNKNOWN -> {
            Box(
                modifier = modifier
            )
        }
    }
}

@Composable
fun SbasFlag(status: SatelliteStatus, modifier: Modifier = Modifier) {
    when (status.sbasType) {
        SbasType.WAAS -> {
            FlagImage(R.drawable.ic_flag_usa, R.string.waas_content_description, modifier)
        }
        SbasType.EGNOS -> {
            FlagImage(R.drawable.ic_flag_european_union, R.string.egnos_content_description, modifier)
        }
        SbasType.GAGAN -> {
            FlagImage(R.drawable.ic_flag_india, R.string.gagan_content_description, modifier)
        }
        SbasType.MSAS -> {
            FlagImage(R.drawable.ic_flag_japan, R.string.msas_content_description, modifier)
        }
        SbasType.SDCM -> {
            FlagImage(R.drawable.ic_flag_russia, R.string.sdcm_content_description, modifier)
        }
        SbasType.SNAS -> {
            FlagImage(R.drawable.ic_flag_china, R.string.snas_content_description, modifier)
        }
        SbasType.SACCSA -> {
            FlagImage(R.drawable.ic_flag_icao, R.string.saccsa_content_description, modifier)
        }
        SbasType.SOUTHPAN -> {
            FlagImage(R.drawable.ic_flag_southpan, R.string.southpan_content_description, modifier)
        }
        SbasType.KASS -> {
            FlagImage(R.drawable.ic_flag_south_korea, R.string.kass_content_description, modifier)
        }
        SbasType.PAK_SBAS -> {
            FlagImage(R.drawable.ic_flag_pakistan, R.string.pak_sbas_content_description, modifier)
        }
        SbasType.ANGA -> {
            FlagImage(R.drawable.ic_flag_african_union, R.string.anga_content_description, modifier)
        }
        SbasType.A_SBAS -> {
            FlagImage(R.drawable.ic_flag_algeria, R.string.a_sbas_content_description, modifier)
        }
        SbasType.UK_SBAS -> {
            FlagImage(R.drawable.ic_flag_united_kingdom, R.string.uk_sbas_content_description, modifier)
        }
        SbasType.UNKNOWN -> {
            Box(
                modifier = modifier
            )
        }
    }
}

private val FLAG_WIDTH = FlagBitmapCache.FLAG_WIDTH_DP.dp
private val FLAG_HEIGHT = FlagBitmapCache.FLAG_HEIGHT_DP.dp

@Composable
private fun rememberFlagPainter(@DrawableRes flagId: Int): Painter {
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { FLAG_WIDTH.roundToPx().coerceAtLeast(1) }
    val heightPx = with(density) { FLAG_HEIGHT.roundToPx().coerceAtLeast(1) }
    return remember(flagId, widthPx, heightPx) {
        BitmapPainter(FlagBitmapCache.getBitmap(context, flagId, widthPx, heightPx).asImageBitmap())
    }
}

@Composable
fun FlagImage(@DrawableRes flagId: Int, @StringRes contentDescriptionId: Int, modifier: Modifier) {
    Box(
        modifier = modifier.padding(start = 3.dp, end = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .border(BorderStroke(1.dp, Color.Black))
        ) {
            Image(
                painter = rememberFlagPainter(flagId),
                contentDescription = stringResource(id = contentDescriptionId),
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .padding(1.dp)
                    .size(FLAG_WIDTH, FLAG_HEIGHT)
            )
        }
    }
}

@Composable
fun CarrierFrequency(
    satelliteStatus: SatelliteStatus,
    modifier: Modifier,
    hasError: Boolean = false,
) {
    if (satelliteStatus.hasCarrierFrequency) {
        val carrierLabel = CarrierFreqUtils.getCarrierFrequencyLabel(satelliteStatus)
        val errorColor = signalErrorColor()
        if (carrierLabel != CarrierFreqUtils.CF_UNKNOWN) {
            if (hasError) {
                Row(
                    modifier = modifier.padding(start = 3.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = carrierLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = errorColor,
                        textAlign = TextAlign.Start,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_signal_error),
                        contentDescription = stringResource(R.string.signal_error_content_description),
                        tint = errorColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else {
                StatusValue(carrierLabel, modifier)
            }
        } else {
            // Shrink the size so we can show raw number, convert Hz to MHz
            val carrierMhz = MathUtils.toMhz(satelliteStatus.carrierFrequencyHz)
            Row(
                modifier = modifier.padding(start = 3.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = String.format(Locale.getDefault(), "%.3f", carrierMhz),
                    fontSize = 9.sp,
                    fontWeight = if (hasError) FontWeight.Bold else FontWeight.Normal,
                    color = if (hasError) errorColor else Color.Unspecified,
                    textAlign = TextAlign.Start,
                )
                if (hasError) {
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_signal_error),
                        contentDescription = stringResource(R.string.signal_error_content_description),
                        tint = errorColor,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    } else {
        Box(
            modifier = modifier
        )
    }
}

@Composable
fun Cn0(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    if (satelliteStatus.cn0DbHz != SatelliteStatus.NO_DATA) {
        StatusValue(String.format("%.1f", satelliteStatus.cn0DbHz), modifier)
    } else {
        StatusValue("", modifier)
    }
}

@Composable
fun AEU(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    val flags = CharArray(3)
    flags[0] = if (satelliteStatus.hasAlmanac) 'A' else ' '
    flags[1] = if (satelliteStatus.hasEphemeris) 'E' else ' '
    flags[2] = if (satelliteStatus.usedInFix) 'U' else ' '
    StatusValue(String(flags), modifier)
}

@Composable
fun Elevation(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    if (satelliteStatus.elevationDegrees != SatelliteStatus.NO_DATA) {
        StatusValue(
            stringResource(
                R.string.gps_elevation_column_value,
                satelliteStatus.elevationDegrees
            ).trimZeros(),
            modifier
        )
    } else {
        StatusValue("", modifier)
    }
}

private fun String.trimZeros(): String {
    return this.replace(".0", "")
        .replace(",0", "")
}

@Composable
fun Azimuth(satelliteStatus: SatelliteStatus, modifier: Modifier) {
    if (satelliteStatus.azimuthDegrees != SatelliteStatus.NO_DATA) {
        StatusValue(
            stringResource(
                R.string.gps_azimuth_column_value,
                satelliteStatus.azimuthDegrees
            ).trimZeros(),
            modifier
        )
    } else {
        StatusValue("", modifier)
    }
}

@Composable
fun StatusRowHeader(isGnss: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(top = 5.dp, start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val small = Modifier.defaultMinSize(minWidth = dimensionResource(com.android.gpstest.library.R.dimen.min_column_width_small))
        val cfCol = Modifier.defaultMinSize(minWidth = CF_COLUMN_MIN_WIDTH)
        val medium = Modifier.defaultMinSize(minWidth = dimensionResource(com.android.gpstest.library.R.dimen.min_column_width_medium))
        val large = Modifier.defaultMinSize(dimensionResource(com.android.gpstest.library.R.dimen.min_column_width_large))

        StatusLabel(com.android.gpstest.library.R.string.id_column_label, small)
        if (isGnss) {
            StatusLabel(com.android.gpstest.library.R.string.gnss_flag_image_label, large)
        } else {
            StatusLabel(com.android.gpstest.library.R.string.sbas_flag_image_label, large)
        }
        StatusLabel(com.android.gpstest.library.R.string.cf_column_label, cfCol)
        StatusLabel(com.android.gpstest.library.R.string.gps_cn0_column_label, medium)
        StatusLabel(com.android.gpstest.library.R.string.flags_aeu_column_label, medium)
        StatusLabel(com.android.gpstest.library.R.string.elevation_column_label, medium)
        StatusLabel(com.android.gpstest.library.R.string.azimuth_column_label, medium)
    }
}

@Composable
fun StatusLabel(@StringRes id: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(id),
        modifier = modifier.padding(start = 3.dp, end = 3.dp),
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        textAlign = TextAlign.Start
    )
}

@Composable
fun StatusValue(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 3.dp, end = 3.dp),
        fontSize = 13.sp,
        textAlign = TextAlign.Start
    )
}

@Composable
fun NotAvailable(isGnss: Boolean) {
    val message = if (isGnss) {
        stringResource(R.string.gnss_not_available)
    } else {
        stringResource(R.string.sbas_not_available)
    }
    NotAvailableText(message)
}

@Composable
fun NotAvailableText(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(10.dp),
        fontSize = 13.sp,
        textAlign = TextAlign.Center
    )
}

@Composable
fun StatusRowFooter() {
    Spacer(modifier = Modifier.padding(bottom = 5.dp))
}
