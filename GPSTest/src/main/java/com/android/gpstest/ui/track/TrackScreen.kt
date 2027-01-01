/*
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
package com.android.gpstest.ui.track

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.io.GpxTrackRecorder
import com.android.gpstest.io.GpxTrackStats
import com.android.gpstest.io.GpxTrackStatsAccumulator
import com.android.gpstest.library.util.PreferenceUtil
import com.android.gpstest.ui.status.preferenceState
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.AxisBase
import com.github.mikephil.charting.components.LimitLine
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import java.text.DateFormat
import java.text.DecimalFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * @param visible false while another screen (e.g. Map) covers this one. Then, and while the app is
 * in the background, nothing here is updated: a track can be recorded for hours with the phone in
 * a pocket
 */
@Composable
fun TrackScreen(visible: Boolean = true) {
    val state by GpxTrackRecorder.state.collectWhile(visible)
    val stats by GpxTrackRecorder.stats.collectWhile(visible)

    val s = stats
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(5.dp)
    ) {
        if (state.unsavedPoints > 0) UnsavedCard(state.unsavedPoints)
        if (s == null) {
            Text(
                text = stringResource(R.string.track_empty),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                textAlign = TextAlign.Center
            )
        } else {
            TrackContent(s, state, visible)
        }
    }
}

/** Runs [block] while the screen is [visible] and the app in the foreground */
@Composable
private fun WhileShown(visible: Boolean, key: Any?, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(visible, lifecycle, key) {
        if (visible) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() }
    }
}

@Composable
private fun <T> StateFlow<T>.collectWhile(visible: Boolean): State<T> {
    val flow = this
    val shown = remember(flow) { mutableStateOf(flow.value) }
    WhileShown(visible, flow) { flow.collect { shown.value = it } }
    return shown
}

/** The last points of a track couldn't be written, e.g. as there's no space left */
@Composable
private fun UnsavedCard(points: Int) {
    TrackCard(R.string.track_unsaved_title) {
        Text(stringResource(R.string.track_unsaved, points), fontSize = 14.sp)
        TextButton(onClick = { GpxTrackRecorder.retrySaving() }) {
            Text(stringResource(R.string.track_unsaved_retry))
        }
    }
}

@Composable
private fun TrackContent(s: GpxTrackStats, state: GpxTrackRecorder.State, visible: Boolean) {
    // The settings TrackUnits reads: the screen stays open behind Settings, so it has to follow them
    val unitSettings = listOf(
        R.string.pref_key_preferred_distance_units_v2,
        R.string.pref_key_preferred_track_distance_units,
        R.string.pref_key_preferred_speed_units_v2
    ).map { preferenceState(it) { p, key -> p.getString(key, null) }.value }
    val units = remember(unitSettings) { TrackUnits.fromPrefs() }
    val satellitesUsed = stringResource(R.string.track_marker_satellites)
    // Order and visibility from the "Arrange cards" dialog (the toolbar's filter button)
    val savedCards: String? by preferenceState(R.string.pref_key_track_cards) { p, key ->
        p.getString(key, null)
    }
    // Number of bars wanted in the speed distribution, set with the slider under that chart
    val speedBars: Int by preferenceState(R.string.pref_key_track_speed_bars) { p, key ->
        p.getInt(key, TrackSpeedDistribution.TARGET_BINS)
            .takeIf { it in TrackSpeedDistribution.BAR_OPTIONS } ?: TrackSpeedDistribution.TARGET_BINS
    }
    val sections = remember(savedCards) {
        parseTrackSections(savedCards).filter { it.shown }.map { it.section }
    }
    // Charts need at least two points. What they show is remembered below, so they're only drawn
    // again when there are new samples or other units, not with every new value in the other cards
    val samples = s.samples
    val charted = samples.size >= 2
    Column {
        sections.forEach { section ->
            // Keyed, so a chart keeps its state (zoom, selected point) when the order changes
            key(section) {
                when (section) {
                    TrackSection.SUMMARY -> {
                        TrackCard(if (state.isRecording) R.string.track_title_recording else R.string.track_title_last) {
                            StatRow(R.string.track_started, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.startTime)))
                            TimeRows(s, state.isRecording, visible)
                            StatRow(R.string.track_distance, units.distance(s.distanceMeters))
                        }
                    }
                    TrackSection.SPEED -> {
                        TrackCard(R.string.track_section_speed) {
                            // The current speed only means something while recording
                            if (state.isRecording) {
                                StatRow(R.string.track_speed_current, s.currentSpeed?.let { units.speed(it.toDouble()) } ?: DASH)
                                StatRow(R.string.track_direction, s.currentBearing?.let { TrackUnits.direction(it) } ?: DASH)
                            }
                            StatRow(R.string.track_avg_speed, s.averageMovingSpeed?.let { units.speed(it) } ?: DASH)
                            // Pace (time per km, mi or nmi in the track distance unit) next to the
                            // speeds; a dash where it means nothing (slower than walking)
                            if (state.isRecording) {
                                StatRow(R.string.track_pace_current, s.currentSpeed?.let { units.pace(it.toDouble()) } ?: DASH)
                            }
                            StatRow(R.string.track_avg_pace, s.averageMovingSpeed?.let { units.pace(it) } ?: DASH)
                            StatRow(R.string.track_avg_speed_total, s.averageSpeed?.let { units.speed(it) } ?: DASH)
                            StatRow(R.string.track_max_speed, s.maxSpeed?.let { units.speed(it.toDouble()) } ?: DASH)
                        }
                    }
                    TrackSection.ELEVATION -> {
                        TrackCard(R.string.track_section_elevation) {
                            StatRow(R.string.track_elevation_current, s.currentElevation?.let { units.height(it) } ?: DASH)
                            StatRow(R.string.track_elevation_min, s.minElevation?.let { units.height(it) } ?: DASH)
                            StatRow(R.string.track_elevation_max, s.maxElevation?.let { units.height(it) } ?: DASH)
                            StatRow(R.string.track_ascent, units.height(s.ascentMeters))
                            StatRow(R.string.track_descent, units.height(s.descentMeters))
                            if (state.isRecording) {
                                StatRow(
                                    R.string.track_gradient_current,
                                    s.currentGradient?.let { String.format(Locale.getDefault(), "%+.1f %%", it) } ?: DASH
                                )
                            }
                            StatRow(
                                R.string.track_gradient_climb,
                                s.steepestClimb?.let { String.format(Locale.getDefault(), "%.1f %%", it) } ?: DASH
                            )
                            StatRow(
                                R.string.track_gradient_descent,
                                s.steepestDescent?.let { String.format(Locale.getDefault(), "%.1f %%", -it) } ?: DASH
                            )
                            StatRow(
                                R.string.track_elevation_source,
                                stringResource(
                                    if (s.elevationFromBarometer) R.string.track_elevation_source_barometer
                                    else R.string.track_elevation_source_gnss
                                )
                            )
                        }
                    }
                    TrackSection.GNSS -> {
                        TrackCard(R.string.track_section_gnss) {
                            // Current values only while recording, like the current speed
                            if (state.isRecording) {
                                StatRow(R.string.track_sats_current, s.currentSatellites?.toString() ?: DASH)
                            }
                            StatRow(R.string.track_avg_sats, s.avgSatellites?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: DASH)
                            if (state.isRecording) {
                                StatRow(R.string.track_accuracy_current, s.currentAccuracy?.let { units.accuracy(it.toDouble()) } ?: DASH)
                            }
                            StatRow(R.string.track_avg_accuracy, s.avgAccuracy?.let { units.accuracy(it) } ?: DASH)
                            StatRow(R.string.track_avg_hdop, s.avgHdop?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: DASH)
                            StatRow(R.string.track_dual_freq, s.dualFrequencyShare?.let { percent(it) } ?: DASH)
                            StatRow(R.string.track_sbas, s.sbasShare?.let { percent(it) } ?: DASH)
                            if (s.osnmaPoints > 0) {
                                StatRow(R.string.track_osnma_all, percent(s.osnmaAllAuthenticated.toDouble() / s.osnmaPoints))
                                StatRow(R.string.track_osnma_failed, s.osnmaFailedPoints.toString())
                            }
                        }
                    }
                    TrackSection.BATTERY -> {
                        if (s.batteryStart != null) {
                            TrackCard(R.string.track_section_battery) {
                                StatRow(R.string.track_battery_start, percentPoints(s.batteryStart))
                                StatRow(
                                    if (state.isRecording) R.string.track_battery_now else R.string.track_battery_end,
                                    s.batteryLast?.let { percentPoints(it) } ?: DASH
                                )
                                if (s.batteryCharged) {
                                    StatRow(R.string.track_battery_used, stringResource(R.string.track_battery_charged))
                                } else {
                                    StatRow(R.string.track_battery_used, s.batteryUsed?.let { percentPoints(it) } ?: DASH)
                                    StatRow(
                                        R.string.track_battery_rate,
                                        s.batteryPerHour?.let { String.format(Locale.getDefault(), "%.1f %%", it) } ?: DASH
                                    )
                                }
                            }
                        }
                    }
                    TrackSection.FILE -> {
                        TrackCard(R.string.track_section_file) {
                            StatRow(R.string.track_points, s.points.toString())
                            StatRow(R.string.track_segments, s.segments.toString())
                            LogSettingsRows(units)
                            if (state.isRecording) {
                                StatRow(
                                    R.string.track_last_write,
                                    if (state.lastWriteTime > 0) DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(state.lastWriteTime))
                                    else stringResource(R.string.track_not_yet)
                                )
                                StatRow(R.string.track_pending, state.pendingPoints.toString())
                            }
                            StatRow(R.string.track_file, s.fileLocation)
                        }
                    }
                    TrackSection.CHART_DISTANCE -> {
                        if (charted) {
                            ChartCard(
                                stringResource(R.string.track_chart_distance, units.distanceAxisUnit),
                                stringResource(R.string.track_chart_axis_minutes),
                                remember(samples, units) {
                                    samples.map { Entry(it.seconds / 60f, units.distanceAxis(it.distanceMeters)) }
                                },
                                xText = ::elapsed,
                                yText = { units.distanceAxisValue(it) }
                            )
                        }
                    }
                    TrackSection.SPLITS -> {
                        if (charted) {
                            val splits = remember(samples, units) {
                                TrackSplits.compute(
                                    samples.map { it.seconds.toDouble() },
                                    samples.map { it.distanceMeters.toDouble() },
                                    units.metersPerDistanceUnit.toDouble()
                                )
                            }
                            if (splits.isNotEmpty()) {
                                SplitsCard(splits, units.distanceAxisUnit)
                            }
                        }
                    }
                    TrackSection.CHART_ELEVATION -> {
                        if (charted) {
                            val elevation = remember(samples, units) {
                                samples.mapNotNull { p -> p.elevation?.let { Entry(units.distanceAxis(p.distanceMeters), units.heightValue(it)) } }
                            }
                            if (elevation.size >= 2) {
                                ChartCard(
                                    stringResource(R.string.track_chart_elevation, units.heightUnit),
                                    stringResource(R.string.track_chart_axis_distance, units.distanceAxisUnit),
                                    elevation,
                                    xText = { units.distanceAxisValue(it) },
                                    yText = { units.heightValueText(it) },
                                    average = elevation.map { it.y.toDouble() }.average().toFloat(),
                                    averageText = { units.heightValueText(it) }
                                )
                            }
                        }
                    }
                    TrackSection.CHART_SPEED -> {
                        if (charted) {
                            val speed = remember(samples, units) {
                                samples.mapNotNull { p -> p.speed?.let { Entry(p.seconds / 60f, units.speedValue(it)) } }
                            }
                            if (speed.size >= 2) {
                                ChartCard(
                                    stringResource(R.string.track_chart_speed, units.speedUnit),
                                    stringResource(R.string.track_chart_axis_minutes),
                                    speed,
                                    xText = ::elapsed,
                                    yText = { units.speedValueText(it) },
                                    // Moving time only, the same as the average speed in the overview
                                    average = s.averageMovingSpeed?.let { units.speedValue(it.toFloat()) },
                                    averageText = { units.speedValueText(it) },
                                    averageLabel = R.string.track_chart_average_moving
                                )
                            }
                        }
                    }
                    TrackSection.CHART_SPEED_DISTRIBUTION -> {
                        if (charted) {
                            val distribution = remember(samples, units, speedBars) {
                                TrackSpeedDistribution.compute(
                                    samples.map { it.seconds.toDouble() },
                                    samples.map { p -> p.speed?.let { units.speedValue(it).toDouble() } },
                                    units.speedValue(GpxTrackStatsAccumulator.MOVING_SPEED).toDouble(),
                                    speedBars
                                )
                            }
                            if (distribution != null) {
                                SpeedDistributionCard(
                                    distribution,
                                    units.speedUnit,
                                    average = s.averageMovingSpeed?.let { units.speedValue(it.toFloat()) },
                                    averageText = { units.speedValueText(it) },
                                    bars = speedBars,
                                    onBarsChange = ::saveSpeedBars
                                )
                            }
                        }
                    }
                    TrackSection.CHART_SATELLITES -> {
                        if (charted) {
                            val sats = remember(samples) {
                                samples.filter { it.satellites > 0 }.map { Entry(it.seconds / 60f, it.satellites.toFloat()) }
                            }
                            if (sats.size >= 2) {
                                ChartCard(
                                    stringResource(R.string.track_chart_satellites),
                                    stringResource(R.string.track_chart_axis_minutes),
                                    sats,
                                    xText = ::elapsed,
                                    yText = { String.format(satellitesUsed, it.roundToInt()) },
                                    average = s.avgSatellites?.toFloat(),
                                    averageText = { String.format(Locale.getDefault(), "%.1f", it) }
                                )
                            }
                        }
                    }
                    TrackSection.CHART_BATTERY -> {
                        if (charted) {
                            val battery = remember(samples) {
                                samples.mapNotNull { p -> p.battery?.let { Entry(p.seconds / 60f, it.toFloat()) } }
                            }
                            if (battery.size >= 2) {
                                ChartCard(
                                    stringResource(R.string.track_chart_battery),
                                    stringResource(R.string.track_chart_axis_minutes),
                                    battery,
                                    xText = ::elapsed,
                                    yText = { percentPoints(it.roundToInt()) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Duration, moving and stopped time. Only these rows are updated every second while recording, so
 * the duration keeps counting between fixes
 */
@Composable
private fun TimeRows(s: GpxTrackStats, isRecording: Boolean, visible: Boolean) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    WhileShown(visible, isRecording) {
        while (isRecording) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val duration = if (isRecording) max(0L, now - s.startTime) else s.durationMillis
    StatRow(R.string.track_duration, DateUtils.formatElapsedTime(duration / 1000))
    StatRow(R.string.track_moving_time, DateUtils.formatElapsedTime(s.movingTimeMillis / 1000))
    // The rest of the duration: stops, and gaps without a fix
    StatRow(R.string.track_stopped_time, DateUtils.formatElapsedTime(max(0L, duration - s.movingTimeMillis) / 1000))
}

/**
 * The settings that decide how often a point is logged and when it's written: GNSS update
 * interval and minimum distance (every fix is recorded), write interval, segment gap and
 * satellite details. They're read when the screen is shown, so they also tell what the next
 * recording will use.
 */
@Composable
private fun LogSettingsRows(units: TrackUnits) {
    val seconds = DecimalFormat("0.##").format(PreferenceUtil.minTimeMillis(app, prefs) / 1000.0)
    val minDistance = PreferenceUtil.minDistance(app, prefs)
    StatRow(
        R.string.track_logging,
        if (minDistance > 0) {
            stringResource(R.string.track_logging_every_after, seconds, units.height(minDistance.toDouble()))
        } else {
            stringResource(R.string.track_logging_every, seconds)
        }
    )
    val writeMinutes = PreferenceUtil.gpxWriteIntervalMillis(app, prefs) / 60_000L
    StatRow(
        R.string.track_write_interval,
        if (writeMinutes > 0) stringResource(R.string.track_write_every_min, writeMinutes.toInt())
        else stringResource(R.string.track_write_every_point)
    )
    StatRow(
        R.string.track_segment_gap,
        stringResource(
            R.string.track_segment_gap_value,
            (PreferenceUtil.gpxSegmentGapMillis(app, prefs) / 1000L).toInt()
        )
    )
    StatRow(
        R.string.track_satellite_details,
        stringResource(if (PreferenceUtil.gpxIncludeSatellites(app, prefs)) R.string.track_on else R.string.track_off)
    )
}

@Composable
private fun TrackCard(@StringRes title: Int, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(5.dp),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            content()
        }
    }
}

@Composable
private fun StatRow(@StringRes label: Int, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = stringResource(label), fontSize = 14.sp, modifier = Modifier.padding(end = 12.dp))
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
    }
}

/**
 * A line chart of [entries]. Touching it selects the nearest point and shows its values
 * ([xText], [yText]) in a window above it; dragging moves the selection while the chart isn't
 * zoomed in (zoomed in, dragging pans), and a tap elsewhere or on the same point clears it.
 *
 * With an [average], a dashed horizontal line marks it, and the title row shows its value
 * ([averageText], with the [averageLabel] wording).
 */
@Composable
private fun ChartCard(
    title: String,
    xLabel: String,
    entries: List<Entry>,
    xText: (Float) -> String,
    yText: (Float) -> String,
    average: Float? = null,
    averageText: (Float) -> String = { "" },
    @StringRes averageLabel: Int = R.string.track_chart_average
) {
    val lineColor = MaterialTheme.colors.primary.toArgb()
    val textColor = MaterialTheme.colors.onSurface.toArgb()
    val surfaceColor = MaterialTheme.colors.surface.toArgb()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(5.dp),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            ChartTitle(title, average?.let { stringResource(averageLabel, averageText(it)) })
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                factory = { context ->
                    LineChart(context).apply {
                        description.isEnabled = false
                        legend.isEnabled = false
                        setTouchEnabled(true)
                        setPinchZoom(true)
                        setScaleEnabled(true)
                        axisRight.isEnabled = false
                        xAxis.position = XAxis.XAxisPosition.BOTTOM
                        xAxis.setDrawGridLines(false)
                        xAxis.textColor = textColor
                        axisLeft.textColor = textColor
                        setNoDataTextColor(textColor)
                        isHighlightPerTapEnabled = true
                        isHighlightPerDragEnabled = true
                    }
                },
                update = { chart ->
                    // Keep the selected point while the recording adds new ones
                    val selectedX = chart.highlighted?.firstOrNull()?.x
                    val set = LineDataSet(entries, title).apply {
                        color = lineColor
                        lineWidth = 2f
                        setDrawCircles(false)
                        setDrawValues(false)
                        setDrawFilled(true)
                        fillColor = lineColor
                        fillAlpha = 40
                        isHighlightEnabled = true
                        highLightColor = textColor
                        highlightLineWidth = 1f
                        setDrawHorizontalHighlightIndicator(false)
                    }
                    chart.marker =
                        TrackChartMarker(chart.context, xText, yText, textColor, surfaceColor)
                    chart.data = LineData(set)
                    chart.axisLeft.setAverageLine(average)
                    if (selectedX != null) chart.highlightValue(selectedX, 0, false)
                    chart.invalidate()
                }
            )
            Text(
                text = xLabel,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * A bar per split: the time for each km (or mi, or nmi), stops included. The last, unfinished
 * split shows the time for a full unit at its pace. Touching a bar shows its values.
 */
@Composable
private fun SplitsCard(splits: List<TrackSplits.Split>, unit: String) {
    val barColor = MaterialTheme.colors.primary.toArgb()
    val textColor = MaterialTheme.colors.onSurface.toArgb()
    val surfaceColor = MaterialTheme.colors.surface.toArgb()
    val partFormat = stringResource(R.string.track_split_part)
    val title = stringResource(R.string.track_chart_splits, unit)
    // Average time per unit over all splits, stops included: total time over total distance
    val averageMinutes = splits.sumOf { it.fraction }.takeIf { it > 0 }
        ?.let { (splits.sumOf { it.seconds } / it / 60.0).toFloat() }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(5.dp),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            ChartTitle(
                title,
                averageMinutes?.let {
                    stringResource(R.string.track_chart_average, TrackSplits.format(it * 60.0))
                }
            )
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                factory = { context ->
                    BarChart(context).apply {
                        description.isEnabled = false
                        legend.isEnabled = false
                        setTouchEnabled(true)
                        setPinchZoom(false)
                        isDoubleTapToZoomEnabled = false
                        setScaleEnabled(true)
                        axisRight.isEnabled = false
                        axisLeft.axisMinimum = 0f
                        axisLeft.textColor = textColor
                        axisLeft.valueFormatter = object : ValueFormatter() {
                            override fun getFormattedValue(value: Float) =
                                TrackSplits.format(value * 60.0)
                        }
                        xAxis.position = XAxis.XAxisPosition.BOTTOM
                        xAxis.setDrawGridLines(false)
                        xAxis.granularity = 1f
                        xAxis.textColor = textColor
                        setNoDataTextColor(textColor)
                    }
                },
                update = { chart ->
                    val selectedX = chart.highlighted?.firstOrNull()?.x
                    val entries = splits.map {
                        BarEntry(it.number.toFloat(), (it.secondsPerUnit / 60.0).toFloat())
                    }
                    val set = BarDataSet(entries, title).apply {
                        color = barColor
                        setDrawValues(false)
                        highLightColor = textColor
                        highLightAlpha = 60
                    }
                    fun splitAt(x: Float) = splits.firstOrNull { it.number == x.roundToInt() }
                    chart.marker = TrackChartMarker(
                        chart.context,
                        xText = { x ->
                            val split = splitAt(x)
                            if (split != null && split.fraction < 1.0) {
                                String.format(partFormat, unit, split.number, split.fraction)
                            } else {
                                "$unit ${x.roundToInt()}"
                            }
                        },
                        yText = { y -> TrackSplits.format(y * 60.0) },
                        textColor = textColor,
                        backgroundColor = surfaceColor
                    )
                    chart.data = BarData(set).apply { barWidth = 0.8f }
                    chart.axisLeft.setAverageLine(averageMinutes)
                    if (selectedX != null) chart.highlightValue(selectedX, 0, false)
                    chart.invalidate()
                }
            )
            Text(
                text = stringResource(R.string.track_chart_axis_splits, unit),
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Speed distribution: one bar per speed range with its share of the moving time, so the tallest
 * bar is the dominant speed. Touching a bar shows the range, share and time.
 */
@Composable
private fun SpeedDistributionCard(
    d: TrackSpeedDistribution.Distribution,
    unit: String,
    average: Float? = null,
    averageText: (Float) -> String = { "" },
    bars: Int = TrackSpeedDistribution.TARGET_BINS,
    onBarsChange: (Int) -> Unit = {}
) {
    val barColor = MaterialTheme.colors.primary.toArgb()
    val textColor = MaterialTheme.colors.onSurface.toArgb()
    val surfaceColor = MaterialTheme.colors.surface.toArgb()
    val decimals = TrackSpeedDistribution.decimals(d.binWidth)
    fun speed(v: Double) = String.format(Locale.getDefault(), "%.${decimals}f", v)
    fun range(bin: TrackSpeedDistribution.Bin) = "${speed(bin.from)}–${speed(bin.to)} $unit"
    val title = stringResource(R.string.track_chart_speed_distribution, unit)
    val shareFormat = stringResource(R.string.track_speed_distribution_share)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(5.dp),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            ChartTitle(title, average?.let { stringResource(R.string.track_chart_average_moving, averageText(it)) })
            d.dominant?.let {
                Text(
                    text = stringResource(
                        R.string.track_speed_distribution_dominant,
                        range(it),
                        sharePercent(d.share(it) * 100)
                    ),
                    fontSize = 14.sp
                )
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                factory = { context ->
                    BarChart(context).apply {
                        description.isEnabled = false
                        legend.isEnabled = false
                        setTouchEnabled(true)
                        setPinchZoom(false)
                        isDoubleTapToZoomEnabled = false
                        setScaleEnabled(true)
                        axisRight.isEnabled = false
                        axisLeft.axisMinimum = 0f
                        axisLeft.textColor = textColor
                        axisLeft.valueFormatter = object : ValueFormatter() {
                            override fun getFormattedValue(value: Float) =
                                String.format(Locale.getDefault(), "%.1f %%", value)
                        }
                        xAxis.position = XAxis.XAxisPosition.BOTTOM
                        xAxis.setDrawGridLines(false)
                        xAxis.granularity = 1f
                        // About 100 bars: only every few gets a label
                        xAxis.setLabelCount(7, false)
                        xAxis.textColor = textColor
                        setNoDataTextColor(textColor)
                    }
                },
                update = { chart ->
                    val selectedX = chart.highlighted?.firstOrNull()?.x
                    fun binAt(x: Float) = d.bins.getOrNull(x.roundToInt())
                    // Each bar is labelled with the lower end of its range
                    chart.xAxis.valueFormatter = object : ValueFormatter() {
                        override fun getFormattedValue(value: Float) =
                            binAt(value)?.let { speed(it.from) } ?: ""
                    }
                    val entries = d.bins.map {
                        BarEntry(it.index.toFloat(), (d.share(it) * 100).toFloat())
                    }
                    val set = BarDataSet(entries, title).apply {
                        color = barColor
                        setDrawValues(false)
                        highLightColor = textColor
                        highLightAlpha = 60
                    }
                    chart.marker = TrackChartMarker(
                        chart.context,
                        xText = { x -> binAt(x)?.let { range(it) } ?: "" },
                        yText = { y ->
                            // The share of the moving time, and the time it stands for
                            val seconds = d.totalSeconds * y / 100.0
                            String.format(shareFormat, sharePercent(y.toDouble()), TrackSplits.format(seconds))
                        },
                        textColor = textColor,
                        backgroundColor = surfaceColor
                    )
                    // Many narrow ranges with almost no gap, so they read as a curve
                    chart.data = BarData(set).apply { barWidth = 0.9f }
                    // Speed is on the x axis here, so the average is a vertical line. Bar i covers
                    // bins[i].from..to and is centred on x = i.
                    chart.xAxis.setAverageLine(
                        average?.let { v ->
                            d.bins.firstOrNull()?.let { ((v - it.from) / d.binWidth - 0.5).toFloat() }
                        }
                    )
                    if (selectedX != null) chart.highlightValue(selectedX, 0, false)
                    chart.invalidate()
                }
            )
            Text(
                text = stringResource(R.string.track_chart_axis_speed_distribution, unit),
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            SpeedBarsSlider(
                bars = bars,
                actualBars = d.bins.size,
                // Widths are round steps like 0.5, 1.5 or 2: one decimal only where needed
                binWidth = String.format(
                    Locale.getDefault(),
                    "%.${decimals}f %s",
                    d.binWidth,
                    unit
                ),
                onBarsChange = onBarsChange
            )
        }
    }
}

/**
 * "Bars" slider under the speed distribution: picks how many speed ranges are wanted, from
 * [TrackSpeedDistribution.BAR_OPTIONS] (stops, not a free value, so the step widths stay round).
 * The number shown next to it is the wanted number; the line below says what the chart actually
 * shows, which is usually somewhat fewer bars (round widths, no empty ranges below the slowest
 * speed).
 *
 * @param bars the wanted number of bars, one of [TrackSpeedDistribution.BAR_OPTIONS]
 * @param actualBars bars in the chart now
 * @param binWidth width of one bar, with the unit
 * @param onBarsChange called with the new wanted number whenever the slider reaches another stop
 */
@Composable
private fun SpeedBarsSlider(
    bars: Int,
    actualBars: Int,
    binWidth: String,
    onBarsChange: (Int) -> Unit
) {
    val options = TrackSpeedDistribution.BAR_OPTIONS
    // Position while dragging. The chart follows as soon as the slider snaps to another stop, not
    // on every pixel: there are only a few stops, so a long track is recomputed at most a few
    // times per drag.
    var position by remember { mutableStateOf(options.indexOf(bars).coerceAtLeast(0).toFloat()) }
    val wanted = options[position.roundToInt().coerceIn(options.indices)]
    // Follow a change made elsewhere, but not the one this drag just saved: resetting the
    // position then would make the thumb jump to the stop under the finger
    LaunchedEffect(bars) {
        if (wanted != bars) position = options.indexOf(bars).coerceAtLeast(0).toFloat()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = stringResource(R.string.track_speed_distribution_bars), fontSize = 13.sp)
        Slider(
            value = position,
            onValueChange = {
                position = it
                val stop = options[it.roundToInt().coerceIn(options.indices)]
                if (stop != bars) onBarsChange(stop)
            },
            valueRange = 0f..(options.size - 1).toFloat(),
            // Stops between the first and the last option
            steps = options.size - 2,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        )
        Text(
            text = wanted.toString(),
            fontSize = 13.sp,
            modifier = Modifier.width(32.dp),
            textAlign = TextAlign.End
        )
    }
    Text(
        text = stringResource(R.string.track_speed_distribution_bars_actual, actualBars, binWidth),
        fontSize = 11.sp,
        fontStyle = FontStyle.Italic,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(0.6f),
        textAlign = TextAlign.End
    )
}

/** Saves the wanted number of bars of the speed distribution; the chart follows via the preference */
private fun saveSpeedBars(bars: Int) {
    prefs.edit { putInt(app.getString(R.string.pref_key_track_speed_bars), bars) }
}

/** Colour of the dashed average lines, a contrast to the charts' primary colour in both themes */
private val AVERAGE_COLOR = Color(0xFFEB6834)

/** Replaces the dashed average line of this axis, or removes it if [value] is null */
private fun AxisBase.setAverageLine(value: Float?) {
    removeAllLimitLines()
    if (value == null || value.isNaN()) return
    addLimitLine(LimitLine(value).apply {
        lineColor = AVERAGE_COLOR.toArgb()
        lineWidth = 1.5f
        enableDashedLine(18f, 12f, 0f)
    })
    // Over the data, so it stays visible on filled areas and bars
    setDrawLimitLinesBehindData(false)
}

/** A chart card's title, with the average (dashed sample and value) at the right if there is one */
@Composable
private fun ChartTitle(title: String, average: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.subtitle1,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        if (average != null) {
            Canvas(modifier = Modifier.size(width = 16.dp, height = 2.dp)) {
                drawLine(
                    AVERAGE_COLOR,
                    Offset(0f, size.height / 2),
                    Offset(size.width, size.height / 2),
                    strokeWidth = size.height,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
                )
            }
            Text(
                text = average,
                fontSize = 12.sp,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 5.dp)
            )
        }
    }
}

private const val DASH = "–"

/** A share in percent: one decimal below 10 %, as single ranges are small with 100 bars */
private fun sharePercent(percent: Double): String =
    if (percent < 9.95) String.format(Locale.getDefault(), "%.1f", percent)
    else String.format(Locale.getDefault(), "%.0f", percent)

private fun percentPoints(value: Int) = String.format(Locale.getDefault(), "%d %%", value)

/** Time since the start of the track, from minutes on the x axis */
private fun elapsed(minutes: Float) = DateUtils.formatElapsedTime((minutes * 60).roundToLong())

private fun percent(share: Double) = String.format(Locale.getDefault(), "%.0f %%", share * 100)
