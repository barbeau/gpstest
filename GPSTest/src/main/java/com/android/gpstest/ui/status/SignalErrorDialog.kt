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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.R
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.IOUtils
import com.android.gpstest.library.util.MathUtils
import com.android.gpstest.library.util.OemBugReportUtils
import com.android.gpstest.library.util.SatelliteUtil.displayNameRes
import com.android.gpstest.library.util.SatelliteUtils
import java.util.Locale

/**
 * Semantic Material error color with >= 4.5:1 WCAG AA contrast on both light (`#FFFFFF`) and dark
 * (`#222222`) card surfaces.
 */
@Composable
fun signalErrorColor(): Color =
    if (MaterialTheme.colors.isLight) Color(0xFFD32F2F) else Color(0xFFFF6B6B)

/** Accessible primary action color on both light and dark dialog surfaces. */
@Composable
private fun dialogActionAccentColor(): Color =
    if (MaterialTheme.colors.isLight) MaterialTheme.colors.primary else Color(0xFF9FA8DA)

/** Holds the tapped [SatelliteStatus] and its detected [SignalError]s for [SignalErrorDialog]. */
data class SelectedSignalError(
    val status: SatelliteStatus,
    val displayLabel: String,
    val errors: List<SignalError>,
)

/**
 * Material Design dialog displaying full OEM / GNSS HAL diagnostic information and one-tap OEM bug
 * reporting when the user taps a signal flagged with an error icon on the Status screen (#889).
 */
@Composable
fun SignalErrorDialog(
    selected: SelectedSignalError,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val errorColor = signalErrorColor()
    val accentColor = dialogActionAccentColor()
    val status = selected.status
    val systemName = stringResource(status.displayNameRes())
    val rawLabel = CarrierFreqUtils.getCarrierFrequencyLabel(status)
    val resolvedLabelDisplay = if (rawLabel == CarrierFreqUtils.CF_UNKNOWN) {
        stringResource(R.string.unknown)
    } else {
        rawLabel
    }
    val freqMhz = MathUtils.toMhz(status.carrierFrequencyHz)
    val satValue = stringResource(
        R.string.signal_error_field_satellite_value,
        systemName,
        status.svid,
    )
    val cfValue = stringResource(
        R.string.signal_error_field_carrier_frequency_value,
        status.carrierFrequencyHz,
        freqMhz,
        resolvedLabelDisplay,
    )
    val showCodeType = SatelliteUtils.isCodeTypeSupported() || status.hasCodeType
    val codeTypeValue = if (status.hasCodeType && !status.codeType.isNullOrBlank()) {
        "\"${status.codeType}\""
    } else {
        stringResource(R.string.signal_error_code_type_not_reported)
    }

    val descriptions = selected.errors.map { err ->
        formatErrorTitleAndBody(err, systemName, status.svid)
    }
    val copiedToast = stringResource(R.string.signal_error_copied)
    val oemChannel = remember(Build.MANUFACTURER, Build.BRAND) {
        OemBugReportUtils.resolveOemChannel()
    }
    val gnssHwModel = remember(context) {
        IOUtils.getGnssHardwareModelName(context)?.trim().orEmpty()
    }
    val issueTitle = stringResource(
        R.string.signal_error_oem_issue_subject,
        "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        systemName,
        status.svid,
        selected.displayLabel,
    )
    val reportText = buildClipboardReport(
        satValue = satValue,
        cfValue = cfValue,
        codeTypeValue = if (showCodeType) codeTypeValue else null,
        gnssHwModel = gnssHwModel,
        descriptions = descriptions,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_signal_error),
                    contentDescription = null,
                    tint = errorColor,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.signal_error_dialog_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colors.onSurface.copy(alpha = 0.06f))
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.signal_error_api_section_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    ApiFieldRow(stringResource(R.string.signal_error_field_satellite), satValue)
                    ApiFieldRow(
                        stringResource(R.string.signal_error_field_carrier_frequency),
                        cfValue,
                    )
                    if (showCodeType) {
                        ApiFieldRow(
                            stringResource(R.string.signal_error_field_code_type),
                            codeTypeValue,
                        )
                    }
                }

                descriptions.forEach { (title, body) ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = title,
                        color = errorColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = body,
                        fontSize = 13.sp,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colors.onSurface.copy(alpha = 0.06f))
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.signal_error_oem_section_title,
                            oemChannel.oemName,
                        ),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = oemChannel.guidanceText(context),
                        fontSize = 12.sp,
                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.85f),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            OemBugReportUtils.launchOemBugReport(
                                context = context,
                                channel = oemChannel,
                                issueTitle = issueTitle,
                                reportText = reportText,
                            )
                        },
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            backgroundColor = Color.Transparent,
                            contentColor = accentColor,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_baseline_launch_24),
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                R.string.signal_error_report_to_oem,
                                oemChannel.oemName,
                            ),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.signal_error_oem_note),
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.75f),
                )
            }
        },
        buttons = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("GPSTest Signal Error", reportText)
                        )
                        Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(text = stringResource(R.string.signal_error_copy))
                }
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        },
    )
}

@Composable
private fun ApiFieldRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.75f),
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun formatErrorTitleAndBody(
    error: SignalError,
    systemName: String,
    svid: Int,
): Pair<String, String> {
    return when (error) {
        is SignalError.UnknownCarrierFrequency -> {
            stringResource(R.string.signal_error_unknown_cf_title) to
                stringResource(
                    R.string.signal_error_unknown_cf_body,
                    error.reportedFrequencyMhz,
                    systemName,
                )
        }
        is SignalError.CodeTypeFrequencyMismatch -> {
            val base = stringResource(
                R.string.signal_error_code_mismatch_body,
                error.reportedCodeType,
                systemName,
                error.carrierLabel,
                error.reportedFrequencyMhz,
                error.validCodeTypesForBand.joinToString(", "),
            )
            val body = if (error.expectedBandsForCodeType.isNotEmpty()) {
                base + " " + stringResource(
                    R.string.signal_error_code_mismatch_expected_band,
                    systemName,
                    error.reportedCodeType,
                    error.expectedBandsForCodeType.joinToString(" / "),
                )
            } else {
                base
            }
            stringResource(R.string.signal_error_code_mismatch_title) to body
        }
        is SignalError.DuplicateCarrierFrequency -> {
            stringResource(R.string.signal_error_duplicate_cf_title, error.carrierLabel) to
                stringResource(
                    R.string.signal_error_duplicate_cf_body,
                    error.duplicateCount,
                    systemName,
                    svid,
                    error.carrierLabel,
                    error.siblingSignalsSummary,
                )
        }
    }
}

private fun buildClipboardReport(
    satValue: String,
    cfValue: String,
    codeTypeValue: String?,
    gnssHwModel: String,
    descriptions: List<Pair<String, String>>,
): String {
    return buildString {
        appendLine("GPSTest Signal API Data Error")
        appendLine(
            String.format(
                Locale.US,
                "Device: %s %s (Android %s, SDK %d, Build %s)",
                Build.MANUFACTURER,
                Build.MODEL,
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Build.DISPLAY,
            )
        )
        if (gnssHwModel.isNotEmpty()) {
            appendLine("GNSS hardware: $gnssHwModel")
        }
        appendLine("Satellite: $satValue")
        appendLine("Carrier frequency: $cfValue")
        if (codeTypeValue != null) {
            appendLine("Code type: $codeTypeValue")
        }
        for ((title, body) in descriptions) {
            appendLine()
            appendLine("- $title: $body")
        }
    }.trimEnd()
}
