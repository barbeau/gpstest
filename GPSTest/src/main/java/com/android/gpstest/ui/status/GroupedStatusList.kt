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

import androidx.annotation.ColorRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.LocalElevationOverlay
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.android.gpstest.R
import com.android.gpstest.library.model.Cn0History
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.model.SignalErrorReport
import com.android.gpstest.library.osnma.OsnmaMark
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.MathUtils
import com.android.gpstest.library.util.SatelliteUtil.displayNameRes
import com.android.gpstest.library.util.SignalErrorUtils
import com.android.gpstest.ui.components.Card
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/**
 * Adds the grouped satellite list to the Status screen's lazy column: one row per satellite (its
 * signals side by side) and the satellites grouped by constellation (GNSS) or SBAS system. Each
 * group looks like a card, its header stays at the top of the screen while its satellites are
 * scrolled, and tapping the header collapses the group.
 *
 * @param historyVersion [Cn0History.version] of [cn0History], so open charts redraw on every
 * update, also when the readings stay the same. As a state, which only the open details read:
 * updates don't recompose the rest of the screen
 * @param listWidth the width of the list: the screen's without navigation bar and cutout
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.groupedStatusItems(
    groups: List<ConstellationGroup>,
    showNotAvailable: Boolean,
    osnmaMarks: Map<Int, OsnmaMark>,
    cn0History: Cn0History?,
    state: GroupedListState,
    historyVersion: State<Long>,
    listWidth: Dp,
) {
    if (groups.isEmpty()) {
        // Like the classic table, nothing is shown for SBAS if there are no SBAS satellites
        if (showNotAvailable) {
            item(key = "gnss_not_available") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(5.dp),
                    elevation = 2.dp
                ) {
                    NotAvailable(true)
                }
            }
        }
        return
    }
    groups.forEach { group ->
        val expanded = group.key !in state.collapsedGroups
        stickyHeader(key = "header_" + group.key) {
            // Above the satellites that scroll under it while it sticks to the top
            GroupSurface(first = true, last = !expanded, modifier = Modifier.zIndex(1f)) {
                GroupHeader(group, groupName(group), expanded) {
                    if (expanded) {
                        state.collapsedGroups.add(group.key)
                    } else {
                        state.collapsedGroups.remove(group.key)
                    }
                }
            }
        }
        if (expanded) {
            val last = group.satellites.lastOrNull()
            items(group.satellites, key = { "satellite_" + it.key }) { satellite ->
                GroupSurface(first = false, last = satellite === last) {
                    Column {
                        Divider()
                        val mark = if (satellite.gnssType == GnssType.GALILEO) {
                            osnmaMarks[satellite.svid]
                        } else {
                            null
                        }
                        val showDetails = satellite.key in state.satellitesWithDetails
                        val errorReport = remember(satellite.signals) {
                            SignalErrorUtils.detectErrors(satellite.signals)
                        }
                        SatelliteRow(
                            satellite = satellite,
                            osnmaMark = mark,
                            groupName = groupName(group),
                            showDetails = showDetails,
                            listWidth = listWidth,
                            errorReport = errorReport,
                            onSignalErrorClick = { state.selectedSignalError = it },
                            onToggle = {
                                if (showDetails) {
                                    state.satellitesWithDetails.remove(satellite.key)
                                } else {
                                    state.satellitesWithDetails.add(satellite.key)
                                }
                            }
                        )
                        if (showDetails) {
                            SatelliteDetails(
                                satellite = satellite,
                                cn0History = cn0History,
                                historyVersion = historyVersion,
                                errorReport = errorReport,
                                onSignalErrorClick = { state.selectedSignalError = it }
                            )
                        }
                    }
                }
            }
        }
        item(key = "gap_" + group.key) {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/** Same corner radius as Material cards */
private val cardCorner = 4.dp

/**
 * Background of one part of a group (header or satellite row), so that the parts together look
 * like one card. Each part is a separate item of the list so that the header can stick to the top.
 * Flat with an outline instead of a card's shadow: a shadow per part would show as lines between
 * them.
 *
 * @param first the top of the group, with round corners there
 * @param last the bottom of the group, with round corners there
 */
@Composable
private fun GroupSurface(
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val surface = MaterialTheme.colors.surface
    val outline = MaterialTheme.colors.onSurface.copy(alpha = 0.12f)
    val top = if (first) cardCorner else 0.dp
    val bottom = if (last) cardCorner else 0.dp
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 5.dp)
            .drawWithContent {
                drawContent()
                drawGroupOutline(outline, first, last)
            },
        shape = RoundedCornerShape(top, top, bottom, bottom),
        // As light as a card in the dark theme, where the elevation lightens the background
        color = LocalElevationOverlay.current?.apply(surface, 2.dp) ?: surface,
        contentColor = MaterialTheme.colors.onSurface,
        elevation = 0.dp,
        content = content
    )
}

/**
 * The outline of a group's part: left and right, and at the top or bottom of the group with its
 * round corners. Between the parts it stays open, so the outline goes past the part there and is
 * cut off.
 */
private fun DrawScope.drawGroupOutline(color: Color, first: Boolean, last: Boolean) {
    val stroke = 1.dp.toPx()
    val radius = cardCorner.toPx()
    val top = if (first) stroke / 2 else -2 * radius
    val bottom = if (last) size.height - stroke / 2 else size.height + 2 * radius
    clipRect {
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2, top),
            size = Size(size.width - stroke, bottom - top),
            cornerRadius = CornerRadius(radius),
            style = Stroke(stroke)
        )
    }
}

/**
 * What the user opened or collapsed in the grouped list. Kept while the Status screen exists, and
 * also when Android creates it again, e.g. when the phone is rotated (see
 * [rememberGroupedListState]). On a new start all groups are expanded and no signal details are
 * open. Open signal details are also closed whenever the user switches to another screen;
 * collapsed groups stay collapsed.
 */
class GroupedListState(
    satellitesWithDetails: List<String> = emptyList(),
    collapsedGroups: List<String> = emptyList()
) {
    /** Keys of the satellites whose signal details the user opened by tapping them */
    val satellitesWithDetails = satellitesWithDetails.toMutableStateList()

    /** Keys of the groups the user collapsed. Groups are expanded by default. */
    val collapsedGroups = collapsedGroups.toMutableStateList()

    /** Transient dialog state when the user taps an errored signal annotation */
    var selectedSignalError by mutableStateOf<SelectedSignalError?>(null)

    companion object {
        val Saver = listSaver<GroupedListState, List<String>>(
            save = { listOf(ArrayList(it.satellitesWithDetails), ArrayList(it.collapsedGroups)) },
            restore = { GroupedListState(it[0], it[1]) }
        )
    }
}

/** Displays [SignalErrorDialog] whenever [GroupedListState.selectedSignalError] is active. */
@Composable
fun GroupedSignalErrorDialogHost(state: GroupedListState) {
    state.selectedSignalError?.let { selected ->
        SignalErrorDialog(
            selected = selected,
            onDismiss = { state.selectedSignalError = null }
        )
    }
}

/**
 * The state of the grouped list.
 *
 * @param closeDetails closes the open signal details with every value, e.g. when the user switches
 * to another screen. The Status screen is only hidden then, so they would stay open otherwise.
 */
@Composable
fun rememberGroupedListState(closeDetails: Flow<Unit>): GroupedListState {
    val state = rememberSaveable(saver = GroupedListState.Saver) { GroupedListState() }
    LaunchedEffect(state, closeDetails) {
        closeDetails.collect { state.satellitesWithDetails.clear() }
    }
    return state
}

@Composable
private fun GroupHeader(
    group: ConstellationGroup,
    name: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    // Read as one item by screen readers, e.g. "Galileo, 7 of 9 satellites used in fix,
    // average C/N0 34 dB-Hz", with "collapse" or "expand" as the action
    val description = groupDescription(group, name)
    val actionLabel = stringResource(
        if (expanded) R.string.status_a11y_collapse else R.string.status_a11y_expand
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .clearAndSetSemantics {
                contentDescription = description
                heading()
                onClick(label = actionLabel) {
                    onToggle()
                    true
                }
            }
            .padding(start = 9.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Flag(group.representative, Modifier.width(36.dp))
        Text(
            text = name,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier.padding(start = 6.dp)
        )
        Spacer(modifier = Modifier.weight(1f))
        val averageCn0 = group.averageCn0
        val inView = inViewSummary(group)
        Text(
            text = if (averageCn0 != null) {
                stringResource(
                    R.string.status_group_summary_counts_cn0,
                    group.numUsed,
                    inView,
                    averageCn0
                )
            } else {
                stringResource(R.string.status_group_summary_counts, group.numUsed, inView)
            } + if (expanded) "  ▴" else "  ▾",
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun groupName(group: ConstellationGroup): String {
    if (group.gnssType == GnssType.SBAS) {
        return stringResource(
            group.sbasType.displayNameRes(unknownRes = R.string.status_group_sbas_unknown)
        )
    }
    return stringResource(
        group.gnssType.displayNameRes(
            sbasRes = R.string.status_group_unknown,
            unknownRes = R.string.status_group_unknown,
        )
    )
}

// Widths of the parts of a satellite row at the normal font size
private val ID_WIDTH = 54.dp
private val SIGNAL_WIDTH = 98.dp

/** The free space at the end of a signal, part of [SIGNAL_WIDTH] */
private val SIGNAL_GAP = 12.dp
private val POSITION_WIDTH = 76.dp
private val POSITION_WIDTH_WIDE = 90.dp
private val FLAGS_WIDTH_WIDE = 36.dp

/** The font size chosen in the Android settings, at least 1: the widths never get smaller */
@Composable
private fun fontScale(): Float = LocalDensity.current.fontScale.coerceAtLeast(1f)

/** A width for text, larger with a large font */
@Composable
private fun Dp.scaled(): Dp = this * fontScale()

/**
 * How the parts of a satellite row are arranged: depends on the width of the list and on the font
 * size, which makes the row narrower.
 *
 * @param wide elevation, azimuth and flags fit on one line, and three signals as well, so each
 * satellite needs only one line
 * @param signalsPerLine how many signals fit side by side: two on most phones, so three
 * frequencies (e.g. L1, L2, L5) take two lines
 * @param positionBelow with a very large font not even one signal fits next to the elevation,
 * azimuth and flags: these go below the signals then
 */
private class RowLayout(val wide: Boolean, val signalsPerLine: Int, val positionBelow: Boolean)

private fun rowLayout(listWidth: Dp, fontScale: Float): RowLayout {
    val wide = listWidth / fontScale > 450.dp
    val position = if (wide) POSITION_WIDTH_WIDE + FLAGS_WIDTH_WIDE else POSITION_WIDTH
    // 5 dp around the group and 12 dp in the row on each side
    val withoutPosition = listWidth - 34.dp - ID_WIDTH * fontScale
    val signalWidth = SIGNAL_WIDTH * fontScale
    // The last one on a line doesn't need the gap at its end
    fun signalsIn(width: Dp) = ((width + SIGNAL_GAP * fontScale) / signalWidth).toInt()
    val signals = signalsIn(withoutPosition - position * fontScale)
    val positionBelow = signals < 1
    return RowLayout(
        wide,
        (if (positionBelow) signalsIn(withoutPosition) else signals)
            .coerceIn(1, if (wide) 3 else 2),
        positionBelow
    )
}

@Composable
private fun SatelliteRow(
    satellite: GroupedSatellite,
    osnmaMark: OsnmaMark?,
    groupName: String,
    showDetails: Boolean,
    listWidth: Dp,
    errorReport: SignalErrorReport = SignalErrorReport.EMPTY,
    onSignalErrorClick: (SelectedSignalError) -> Unit = {},
    onToggle: () -> Unit
) {
    // Read as one item by screen readers instead of piece by piece (the C/N0 bars have no text).
    // When a signal has an API data error, keep descendant semantics exposed so the error button is
    // individually focusable and clickable by accessibility tools and UI tests.
    val description = satelliteDescription(satellite, osnmaMark, groupName)
    val actionLabel = stringResource(
        if (showDetails) R.string.status_a11y_hide_details else R.string.status_a11y_show_details
    )
    val semanticsModifier = if (errorReport.hasErrors) {
        Modifier.semantics {
            contentDescription = description
        }
    } else {
        Modifier.clearAndSetSemantics {
            contentDescription = description
            onClick(label = actionLabel) {
                onToggle()
                true
            }
        }
    }
    val satDimAlpha = if (satellite.usedInFix) 1f else 0.55f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .then(semanticsModifier)
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .width(ID_WIDTH.scaled())
                .alpha(satDimAlpha),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = satellite.id, fontSize = 13.sp, maxLines = 1, softWrap = false)
            Spacer(modifier = Modifier.width(2.dp))
            OsnmaMarkIcon(osnmaMark)
        }
        val fontScale = fontScale()
        val layout = remember(listWidth, fontScale) { rowLayout(listWidth, fontScale) }
        Column(modifier = Modifier.weight(1f)) {
            satellite.signals.chunked(layout.signalsPerLine).forEach { line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    line.forEach { signal ->
                        SignalCn0(
                            status = signal,
                            satelliteUsed = satellite.usedInFix,
                            signalErrors = errorReport.errorsFor(signal),
                            onSignalErrorClick = onSignalErrorClick,
                        )
                    }
                }
            }
            if (layout.positionBelow) {
                Text(
                    text = elevationAzimuth(satellite.position) + "  " + satellite.aeu,
                    fontSize = 12.sp,
                    modifier = Modifier.alpha(satDimAlpha),
                )
            }
        }
        if (layout.wide && !layout.positionBelow) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.alpha(satDimAlpha),
            ) {
                Text(
                    text = elevationAzimuth(satellite.position),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(POSITION_WIDTH_WIDE.scaled())
                )
                Text(
                    text = satellite.aeu,
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(FLAGS_WIDTH_WIDE.scaled())
                )
            }
        } else if (!layout.positionBelow) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .width(POSITION_WIDTH.scaled())
                    .alpha(satDimAlpha),
            ) {
                Text(
                    text = elevationAzimuth(satellite.position),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    maxLines = 1
                )
                Text(
                    text = satellite.aeu,
                    fontSize = 12.sp,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

private val CARRIER_LABEL_WIDTH = 35.dp

/** Carrier label, a C/N0 bar coloured like the sky view, and the C/N0 value */
@Composable
private fun SignalCn0(
    status: SatelliteStatus,
    satelliteUsed: Boolean,
    signalErrors: List<SignalError> = emptyList(),
    onSignalErrorClick: (SelectedSignalError) -> Unit = {},
) {
    val label = carrierLabel(status)
    val hasError = signalErrors.isNotEmpty()
    val errorColor = signalErrorColor()
    val errorClickLabel = stringResource(R.string.signal_error_tap_for_details)
    // Dim unused satellites (0.55f) or unused signals on a used satellite (0.45f), while keeping
    // error annotations at full opacity so signalErrorColor preserves >= 4.5:1 WCAG AA contrast.
    val signalContentAlpha = when {
        !satelliteUsed -> 0.55f
        !status.usedInFix -> 0.45f
        else -> 1f
    }
    Row(
        modifier = Modifier
            .width(SIGNAL_WIDTH.scaled())
            .let { base ->
                if (hasError) {
                    base.clickable(
                        role = Role.Button,
                        onClickLabel = errorClickLabel,
                    ) {
                        onSignalErrorClick(SelectedSignalError(status, label, signalErrors))
                    }
                } else {
                    base
                }
            }
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasError) {
            Row(
                modifier = Modifier.width(CARRIER_LABEL_WIDTH.scaled()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    fontSize = if (label.length >= 4) 9.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = errorColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(1.dp.scaled()))
                Icon(
                    painter = painterResource(R.drawable.ic_signal_error),
                    contentDescription = stringResource(R.string.signal_error_content_description),
                    tint = errorColor,
                    modifier = Modifier.size(12.dp.scaled()),
                )
            }
        } else {
            Text(
                text = label,
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .width(CARRIER_LABEL_WIDTH.scaled())
                    .alpha(signalContentAlpha)
            )
        }
        val hasCn0 = status.cn0DbHz != SatelliteStatus.NO_DATA
        Box(
            modifier = Modifier
                .alpha(signalContentAlpha)
                .width(28.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colors.onSurface.copy(alpha = 0.12f))
        ) {
            if (hasCn0) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(cn0Fraction(status.cn0DbHz))
                        .background(cn0Color(status.cn0DbHz))
                )
            }
        }
        Text(
            text = if (hasCn0) String.format(Locale.getDefault(), "%.1f", status.cn0DbHz) else "",
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .padding(start = 4.dp)
                .alpha(signalContentAlpha)
        )
    }
}

@Composable
private fun carrierLabel(status: SatelliteStatus): String {
    if (!status.hasCarrierFrequency) return ""
    val label = CarrierFreqUtils.getCarrierFrequencyLabel(status)
    if (label != CarrierFreqUtils.CF_UNKNOWN) return label
    // Unknown band: show the frequency in MHz without decimals to keep it short
    return String.format(Locale.getDefault(), "%.0f", MathUtils.toMhz(status.carrierFrequencyHz))
}

private fun cn0Fraction(cn0: Float): Float {
    val min = LibUIUtils.MIN_VALUE_CN0
    val max = LibUIUtils.MAX_VALUE_CN0
    return ((cn0 - min) / (max - min)).coerceIn(0.08f, 1f)
}

/** The C/N0 values and their colors, from weak to strong, as in GpsSkyView.getSatelliteColor() */
private val CN0_THRESHOLDS = floatArrayOf(
    LibUIUtils.MIN_VALUE_CN0,
    21.67f,
    33.3f,
    LibUIUtils.MAX_VALUE_CN0
)

@Composable
private fun cn0Color(cn0: Float): Color {
    if (cn0 <= CN0_THRESHOLDS.first()) return colorResource(cn0ColorId(0))
    for (i in 0 until CN0_THRESHOLDS.size - 1) {
        if (cn0 <= CN0_THRESHOLDS[i + 1]) {
            val f = (cn0 - CN0_THRESHOLDS[i]) / (CN0_THRESHOLDS[i + 1] - CN0_THRESHOLDS[i])
            return lerp(colorResource(cn0ColorId(i)), colorResource(cn0ColorId(i + 1)), f)
        }
    }
    return colorResource(cn0ColorId(CN0_THRESHOLDS.size - 1))
}

@ColorRes
private fun cn0ColorId(threshold: Int): Int = when (threshold) {
    0 -> R.color.gray
    1 -> R.color.red
    2 -> R.color.yellow
    else -> R.color.green
}

private fun elevationAzimuth(status: SatelliteStatus): String =
    "${degrees(status.elevationDegrees)} · ${degrees(status.azimuthDegrees)}"

/** An elevation or azimuth, e.g. "45°", or "–" if it's unknown */
private fun degrees(value: Float, decimals: Int = 0): String =
    if (value == SatelliteStatus.NO_DATA) "–"
    else String.format(Locale.getDefault(), "%.${decimals}f°", value)

/** The [parts] that aren't null as one text, e.g. "1575.420 MHz, C/N0 42.0 dB-Hz, used in fix" */
@Composable
private fun joined(vararg parts: String?): String =
    parts.filterNotNull().joinToString(stringResource(R.string.status_separator))

/**
 * Details shown below a satellite after tapping it: per signal the exact carrier frequency, the
 * C/N0 with one decimal and, if the device reports it, the baseband C/N0; then the exact elevation
 * and azimuth
 */
@Composable
private fun SatelliteDetails(
    satellite: GroupedSatellite,
    cn0History: Cn0History?,
    historyVersion: State<Long>,
    errorReport: SignalErrorReport = SignalErrorReport.EMPTY,
    onSignalErrorClick: (SelectedSignalError) -> Unit = {},
) {
    // Read here, not further up, so an update of the history only recomposes the open details. The
    // right edge of the charts is now, on the history's clock, so the signals' charts line up and
    // a time without reception shows as empty space on the right
    val version = historyVersion.value
    val nowMillis = remember(version) { cn0History?.nowMillis() ?: 0L }
    val hasHistory = cn0History != null && satellite.signals.any { cn0History.hasSamples(it) }
    val errorColor = signalErrorColor()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.onSurface.copy(alpha = 0.05f))
            .padding(start = 12.dp + ID_WIDTH.scaled(), end = 12.dp, top = 4.dp, bottom = 6.dp)
    ) {
        satellite.signals.forEach { status ->
            val rawCarrierLabel = carrierLabel(status)
            val label = rawCarrierLabel.ifEmpty { "\u2013" }
            val frequency = if (status.hasCarrierFrequency) {
                stringResource(
                    R.string.status_details_frequency,
                    MathUtils.toMhz(status.carrierFrequencyHz)
                )
            } else {
                stringResource(R.string.status_details_no_frequency)
            }
            val cn0 = if (status.cn0DbHz != SatelliteStatus.NO_DATA) {
                stringResource(R.string.status_details_cn0, status.cn0DbHz)
            } else {
                stringResource(R.string.status_details_no_cn0)
            }
            val baseband = if (status.hasBasebandCn0DbHz &&
                status.basebandCn0DbHz != SatelliteStatus.NO_DATA
            ) {
                stringResource(R.string.status_details_baseband_cn0, status.basebandCn0DbHz)
            } else {
                null
            }
            val used = stringResource(
                if (status.usedInFix) R.string.status_used else R.string.status_not_used
            )
            // Once per update, as it goes through all samples of the window
            val average = remember(status, cn0History, version) {
                cn0History?.average(status, nowMillis)
            }
            val averageText = average?.let { stringResource(R.string.status_details_cn0_average, it) }
            Text(
                text = stringResource(
                    R.string.status_details_signal,
                    label,
                    joined(frequency, cn0, averageText, baseband, used)
                ),
                fontSize = 12.sp
            )
            val signalErrors = errorReport.errorsFor(status)
            if (signalErrors.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clickable(role = Role.Button) {
                            onSignalErrorClick(
                                SelectedSignalError(status, rawCarrierLabel, signalErrors)
                            )
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_signal_error),
                        contentDescription = null,
                        tint = errorColor,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.signal_error_details_inline),
                        color = errorColor,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                    )
                }
            }
            if (cn0History != null && hasHistory) {
                Cn0Chart(
                    status = status,
                    history = cn0History,
                    version = version,
                    nowMillis = nowMillis,
                    average = average,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                )
            }
        }
        if (cn0History != null && hasHistory) {
            Text(
                text = stringResource(
                    R.string.status_details_history_caption,
                    cn0History.windowMillis / 60_000
                ),
                fontSize = 11.sp,
                modifier = Modifier.alpha(0.7f)
            )
        }
        val position = satellite.position
        if (position.elevationDegrees != SatelliteStatus.NO_DATA ||
            position.azimuthDegrees != SatelliteStatus.NO_DATA
        ) {
            Text(
                text = stringResource(
                    R.string.status_details_position,
                    degrees(position.elevationDegrees, decimals = 1),
                    degrees(position.azimuthDegrees, decimals = 1)
                ),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/**
 * The "in view" part of a group header: "8/12 in view" (received / above the horizon), or
 * "8 in view" if the device only lists the satellites it receives
 */
@Composable
private fun inViewSummary(group: ConstellationGroup): String {
    val received = group.numReceived
    val aboveHorizon = group.numAboveHorizon
    return if (aboveHorizon > received) {
        stringResource(R.string.status_group_in_view_possible, received, aboveHorizon)
    } else {
        stringResource(R.string.status_group_in_view, received)
    }
}

/** Screen reader text for a group header */
@Composable
private fun groupDescription(group: ConstellationGroup, name: String): String {
    val averageCn0 = group.averageCn0
    return joined(
        stringResource(
            R.string.status_a11y_group,
            name,
            group.numUsed,
            group.numReceived,
            group.numAboveHorizon
        ),
        if (averageCn0 != null) stringResource(R.string.status_a11y_group_cn0, averageCn0) else null
    )
}

/**
 * Screen reader text for a satellite row, e.g. "Galileo 6, navigation data authenticated by
 * Galileo OSNMA, E1 41.9 dB-Hz, E5a 28.6 dB-Hz, elevation 62 degrees, azimuth 214 degrees, used in
 * fix"
 */
@Composable
private fun satelliteDescription(
    satellite: GroupedSatellite,
    osnmaMark: OsnmaMark?,
    groupName: String
): String {
    val parts = mutableListOf(
        stringResource(R.string.status_a11y_satellite, groupName, satellite.svid)
    )
    if (osnmaMark != null) {
        parts.add(
            stringResource(
                if (osnmaMark == OsnmaMark.AUTHENTICATED) {
                    R.string.osnma_mark_authenticated
                } else {
                    R.string.osnma_mark_failed
                }
            )
        )
    }
    satellite.signals.forEach { status ->
        val label = carrierLabel(status)
        if (status.cn0DbHz != SatelliteStatus.NO_DATA) {
            parts.add(stringResource(R.string.status_a11y_signal, label, status.cn0DbHz).trim())
        } else if (label.isNotEmpty()) {
            parts.add(label)
        }
    }
    val position = satellite.position
    if (position.elevationDegrees != SatelliteStatus.NO_DATA) {
        parts.add(stringResource(R.string.status_a11y_elevation, position.elevationDegrees))
    }
    if (position.azimuthDegrees != SatelliteStatus.NO_DATA) {
        parts.add(stringResource(R.string.status_a11y_azimuth, position.azimuthDegrees))
    }
    parts.add(
        stringResource(if (satellite.usedInFix) R.string.status_used else R.string.status_not_used)
    )
    return joined(*parts.toTypedArray())
}

private const val CHART_MIN_CN0 = 10f
private const val CHART_MAX_CN0 = 50f

/**
 * C/N0 of the signal of [status] over time, from 10 to 50 dB-Hz with grid lines at 20, 30 and
 * 40 dB-Hz. The right edge is [nowMillis], the left edge the start of the [history]. The line uses
 * the sky view color of the latest C/N0. It's averaged per pixel column when the history changes
 * ([version]) or the width does ([Cn0History.line]), so drawing only connects the points. A
 * dashed line in the same colour marks the [average] over the window.
 */
@Composable
private fun Cn0Chart(
    status: SatelliteStatus,
    history: Cn0History,
    version: Long,
    nowMillis: Long,
    average: Float?,
    modifier: Modifier = Modifier,
) {
    var width by remember { mutableStateOf(0) }
    val line = remember(status, history, version, width) { history.line(status, width, nowMillis) }
    val lineColor = cn0Color(if (line.size > 0) line.cn0DbHz(line.size - 1) else CHART_MIN_CN0)
    val gridColor = MaterialTheme.colors.onSurface.copy(alpha = 0.12f)
    // Not in the Canvas: it draws every second
    val density = LocalDensity.current
    val dashes = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) }
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { width = it.width }
    ) {
        for (cn0 in 20..40 step 10) {
            val y = chartY(cn0.toFloat())
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (average != null) {
            drawLine(
                lineColor.copy(alpha = 0.75f),
                Offset(0f, chartY(average)),
                Offset(size.width, chartY(average)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashes
            )
        }
        val stroke = 2.dp.toPx()
        for (i in 0 until line.size) {
            val point = Offset(line.column(i) + 0.5f, chartY(line.cn0DbHz(i)))
            if (line.startsSegment(i)) {
                // A dot at the start, so a single sample is visible too
                drawCircle(lineColor, radius = stroke / 2, center = point)
            } else {
                drawLine(
                    lineColor,
                    Offset(line.column(i - 1) + 0.5f, chartY(line.cn0DbHz(i - 1))),
                    point,
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/** The height of [cn0] in the chart */
private fun DrawScope.chartY(cn0: Float): Float {
    val clamped = cn0.coerceIn(CHART_MIN_CN0, CHART_MAX_CN0)
    return size.height * (1f - (clamped - CHART_MIN_CN0) / (CHART_MAX_CN0 - CHART_MIN_CN0))
}
