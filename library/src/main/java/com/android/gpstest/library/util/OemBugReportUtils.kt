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
package com.android.gpstest.library.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import com.android.gpstest.library.R
import java.net.URLEncoder
import java.util.Locale

/**
 * Resolves OEM-specific bug reporting guidance and launches a one-tap bug report flow (copying the
 * diagnostic report to the clipboard and opening the OEM's issue tracker, pre-installed feedback
 * app, or support portal) for major Android device manufacturers.
 */
object OemBugReportUtils {

    private const val GOOGLE_ISSUE_TRACKER_NEW_URL =
        "https://issuetracker.google.com/issues/new?component=192708&template=840533"
    private const val MAX_PREFILL_DESCRIPTION_CHARS = 3500

    /**
     * Bug-reporting metadata for a device manufacturer.
     *
     * @property oemName user-facing OEM brand name (e.g., `"Google"`, `"Samsung"`, `"vivo"`)
     * @property guidanceResId localized instructions explaining how to file the report with [oemName]
     * @property guidanceUsesOemNameArg true when [guidanceResId] formats `%1$s` with [oemName]
     * @property webUrl official bug tracker or feedback portal URL (null for generic share-sheet fallback)
     * @property supportsGoogleIssuePrefill true when [webUrl] accepts `&title=` and `&description=`
     * @property onDeviceDeepLinkUri optional deep-link URI for a pre-installed OEM feedback app
     * @property onDeviceComponent optional `(packageName, className)` of an exported on-device feedback activity
     */
    data class OemBugReportChannel(
        val oemName: String,
        @param:StringRes val guidanceResId: Int,
        val guidanceUsesOemNameArg: Boolean = false,
        val webUrl: String? = null,
        val supportsGoogleIssuePrefill: Boolean = false,
        val onDeviceDeepLinkUri: String? = null,
        val onDeviceComponent: Pair<String, String>? = null,
    ) {
        fun guidanceText(context: Context): String {
            return if (guidanceUsesOemNameArg) {
                context.getString(guidanceResId, oemName)
            } else {
                context.getString(guidanceResId)
            }
        }
    }

    /**
     * Resolves the [OemBugReportChannel] for the given [manufacturer] and [brand] (defaulting to
     * [Build.MANUFACTURER] and [Build.BRAND]).
     */
    @JvmStatic
    @JvmOverloads
    fun resolveOemChannel(
        manufacturer: String? = Build.MANUFACTURER,
        brand: String? = Build.BRAND,
    ): OemBugReportChannel {
        val mfrNorm = normalizeToken(manufacturer)
        val brandNorm = normalizeToken(brand)
        return matchKnownOem(mfrNorm, brandNorm) ?: matchKnownOem(brandNorm, mfrNorm)
            ?: buildGenericChannel(manufacturer, brand)
    }

    private fun matchKnownOem(primary: String, secondary: String): OemBugReportChannel? {
        return when {
            primary == "google" -> OemBugReportChannel(
                oemName = "Google",
                guidanceResId = R.string.signal_error_oem_guidance_google,
                webUrl = GOOGLE_ISSUE_TRACKER_NEW_URL,
                supportsGoogleIssuePrefill = true,
            )
            primary == "samsung" -> OemBugReportChannel(
                oemName = "Samsung",
                guidanceResId = R.string.signal_error_oem_guidance_samsung,
                webUrl = "https://us.community.samsung.com/",
                onDeviceDeepLinkUri = "voc://view/errorReport",
            )
            primary == "xiaomi" || primary == "redmi" || primary == "poco" ||
                primary == "blackshark" || primary == "black shark" -> OemBugReportChannel(
                oemName = "Xiaomi",
                guidanceResId = R.string.signal_error_oem_guidance_xiaomi,
                webUrl = "https://new.c.mi.com/global/",
                onDeviceComponent = "com.miui.bugreport" to
                    "com.miui.bugreport.ui.FeedbackActivity",
            )
            primary == "vivo" || primary == "iqoo" -> OemBugReportChannel(
                oemName = "vivo",
                guidanceResId = R.string.signal_error_oem_guidance_vivo,
                webUrl = "https://www.vivo.com/en/support",
            )
            primary == "oneplus" -> OemBugReportChannel(
                oemName = "OnePlus",
                guidanceResId = R.string.signal_error_oem_guidance_oneplus,
                webUrl = "https://community.oneplus.com/",
            )
            primary == "oppo" -> OemBugReportChannel(
                oemName = "OPPO",
                guidanceResId = R.string.signal_error_oem_guidance_oppo,
                webUrl = "https://community.oppo.com/",
            )
            primary == "realme" -> OemBugReportChannel(
                oemName = "realme",
                guidanceResId = R.string.signal_error_oem_guidance_realme,
                webUrl = "https://c.realme.com/",
            )
            primary == "motorola" || (primary == "lenovo" && secondary == "motorola") ->
                OemBugReportChannel(
                    oemName = "Motorola",
                    guidanceResId = R.string.signal_error_oem_guidance_motorola,
                    webUrl = "https://forums.lenovo.com/t5/Motorola-Community/ct-p/MotorolaCommunity",
                )
            primary == "lenovo" -> OemBugReportChannel(
                oemName = "Lenovo",
                guidanceResId = R.string.signal_error_oem_guidance_lenovo,
                webUrl = "https://forums.lenovo.com/",
            )
            primary == "nothing" || primary == "cmf" -> OemBugReportChannel(
                oemName = "Nothing",
                guidanceResId = R.string.signal_error_oem_guidance_nothing,
                webUrl = "https://nothing.tech/pages/contact-support",
            )
            primary == "asus" -> OemBugReportChannel(
                oemName = "ASUS",
                guidanceResId = R.string.signal_error_oem_guidance_asus,
                webUrl = "https://zentalk.asus.com/",
            )
            primary == "sony" -> OemBugReportChannel(
                oemName = "Sony",
                guidanceResId = R.string.signal_error_oem_guidance_sony,
                webUrl = "https://www.sony.com/electronics/support/mobile-phones-tablets-mobile-phones",
            )
            primary == "honor" -> OemBugReportChannel(
                oemName = "HONOR",
                guidanceResId = R.string.signal_error_oem_guidance_honor,
                webUrl = "https://www.honor.com/global/support/",
            )
            primary == "huawei" -> OemBugReportChannel(
                oemName = "Huawei",
                guidanceResId = R.string.signal_error_oem_guidance_huawei,
                webUrl = "https://consumer.huawei.com/en/support/",
            )
            primary == "fairphone" -> OemBugReportChannel(
                oemName = "Fairphone",
                guidanceResId = R.string.signal_error_oem_guidance_fairphone,
                webUrl = "https://support.fairphone.com/hc/en-us/requests/new",
            )
            primary == "hmd global" || primary == "hmd" || primary == "nokia" ->
                OemBugReportChannel(
                    oemName = "HMD",
                    guidanceResId = R.string.signal_error_oem_guidance_hmd,
                    webUrl = "https://www.hmd.com/support",
                )
            primary == "zte" || primary == "nubia" || primary == "redmagic" ->
                OemBugReportChannel(
                    oemName = "ZTE",
                    guidanceResId = R.string.signal_error_oem_guidance_zte,
                    webUrl = "https://ztedevices.com/en-gl/support/",
                )
            primary == "sharp" -> OemBugReportChannel(
                oemName = "Sharp",
                guidanceResId = R.string.signal_error_oem_guidance_sharp,
                webUrl = "https://jp.sharp/support/aquos/",
            )
            primary == "tecno" -> OemBugReportChannel(
                oemName = "TECNO",
                guidanceResId = R.string.signal_error_oem_guidance_carlcare,
                guidanceUsesOemNameArg = true,
                webUrl = "https://www.carlcare.com/global/support/",
            )
            primary == "infinix" -> OemBugReportChannel(
                oemName = "Infinix",
                guidanceResId = R.string.signal_error_oem_guidance_carlcare,
                guidanceUsesOemNameArg = true,
                webUrl = "https://www.carlcare.com/global/support/",
            )
            primary == "itel" || primary == "transsion" -> OemBugReportChannel(
                oemName = if (primary == "itel") "itel" else "Transsion",
                guidanceResId = R.string.signal_error_oem_guidance_carlcare,
                guidanceUsesOemNameArg = true,
                webUrl = "https://www.carlcare.com/global/support/",
            )
            else -> null
        }
    }

    private fun buildGenericChannel(manufacturer: String?, brand: String?): OemBugReportChannel {
        val raw = manufacturer?.trim().takeUnless { it.isNullOrEmpty() || it.equals("unknown", true) }
            ?: brand?.trim().takeUnless { it.isNullOrEmpty() || it.equals("unknown", true) }
        val displayName = raw?.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
        } ?: "OEM"
        return OemBugReportChannel(
            oemName = displayName,
            guidanceResId = R.string.signal_error_oem_guidance_generic,
            guidanceUsesOemNameArg = true,
            webUrl = null,
        )
    }

    private fun normalizeToken(value: String?): String {
        return value?.trim()?.lowercase(Locale.US).orEmpty()
    }

    /**
     * Builds the target web URL for [channel], appending URL-encoded `title` and `description`
     * query parameters when [OemBugReportChannel.supportsGoogleIssuePrefill] is true.
     */
    @JvmStatic
    fun buildReportUrl(
        channel: OemBugReportChannel,
        issueTitle: String,
        reportText: String,
    ): String? {
        val baseUrl = channel.webUrl ?: return null
        if (!channel.supportsGoogleIssuePrefill) {
            return baseUrl
        }
        val truncatedBody = if (reportText.length > MAX_PREFILL_DESCRIPTION_CHARS) {
            reportText.take(MAX_PREFILL_DESCRIPTION_CHARS) + "\n…"
        } else {
            reportText
        }
        val encodedTitle = urlEncodeQueryValue(issueTitle)
        val encodedDesc = urlEncodeQueryValue(truncatedBody)
        return "$baseUrl&title=$encodedTitle&description=$encodedDesc"
    }

    /**
     * Formats a plain-text OEM diagnostic report containing device manufacturer, model, Android
     * version/API level, Android software (incremental) build, GNSS hardware model name, raw
     * `GnssStatus` signal values, and RINEX v4.01 error descriptions.
     */
    @JvmStatic
    @JvmOverloads
    fun formatSignalErrorReport(
        satValue: String,
        cfValue: String,
        codeTypeValue: String?,
        gnssHardwareModelName: String?,
        descriptions: List<Pair<String, String>>,
        manufacturer: String? = Build.MANUFACTURER,
        model: String? = Build.MODEL,
        androidVersion: String? = Build.VERSION.RELEASE,
        sdkInt: Int = Build.VERSION.SDK_INT,
        androidSoftwareBuild: String? = Build.VERSION.INCREMENTAL,
    ): String {
        val mfrDisplay = manufacturer?.trim().takeUnless { it.isNullOrEmpty() } ?: "Unknown"
        val modelDisplay = model?.trim().takeUnless { it.isNullOrEmpty() } ?: "Unknown"
        val versionDisplay = androidVersion?.trim().takeUnless { it.isNullOrEmpty() } ?: "Unknown"
        val incrementalDisplay = androidSoftwareBuild?.trim().takeUnless { it.isNullOrEmpty() }
            ?: Build.DISPLAY?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "Unknown"
        val gnssHwDisplay =
            gnssHardwareModelName?.trim().takeUnless { it.isNullOrEmpty() } ?: "Unknown"

        return buildString {
            appendLine("GPSTest Signal API Data Error")
            appendLine("Manufacturer: $mfrDisplay")
            appendLine("Model: $modelDisplay")
            appendLine(
                String.format(
                    Locale.US,
                    "Android version: %s (API %d)",
                    versionDisplay,
                    sdkInt,
                )
            )
            appendLine("Android software build: $incrementalDisplay")
            appendLine("GNSS hardware model name: $gnssHwDisplay")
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

    private fun urlEncodeQueryValue(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }

    /**
     * Copies [reportText] to the clipboard and launches the best available reporting flow for
     * [channel]: pre-installed OEM feedback tool (if exported), official OEM bug report / feedback
     * URL, or the system share sheet for unlisted manufacturers.
     */
    @JvmStatic
    fun launchOemBugReport(
        context: Context,
        channel: OemBugReportChannel,
        issueTitle: String,
        reportText: String,
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("GPSTest Signal Error", reportText))

        // 1. Try pre-installed OEM feedback deep link or exported activity first
        if (tryStartOnDeviceFeedback(context, channel, issueTitle, reportText)) {
            Toast.makeText(
                context,
                context.getString(R.string.signal_error_oem_copied_paste_toast, channel.oemName),
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        // 2. Fall back to official OEM bug tracker / feedback web URL
        val targetUrl = buildReportUrl(channel, issueTitle, reportText)
        if (targetUrl != null) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(viewIntent)
                val toastRes = if (channel.supportsGoogleIssuePrefill) {
                    R.string.signal_error_copied
                } else {
                    R.string.signal_error_oem_copied_paste_toast
                }
                val toastMsg = if (channel.supportsGoogleIssuePrefill) {
                    context.getString(toastRes)
                } else {
                    context.getString(toastRes, channel.oemName)
                }
                Toast.makeText(context, toastMsg, Toast.LENGTH_LONG).show()
                return
            } catch (_: ActivityNotFoundException) {
                // Fall through to share chooser if no browser is installed
            }
        }

        // 3. Generic / no-browser fallback: open system text share sheet pre-populated with report
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, issueTitle)
            putExtra(Intent.EXTRA_TEXT, reportText)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.signal_error_report_to_oem, channel.oemName),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
            Toast.makeText(
                context,
                context.getString(R.string.signal_error_copied),
                Toast.LENGTH_SHORT,
            ).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.known_issues_no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    private fun tryStartOnDeviceFeedback(
        context: Context,
        channel: OemBugReportChannel,
        issueTitle: String,
        reportText: String,
    ): Boolean {
        channel.onDeviceDeepLinkUri?.let { deepLink ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // App not installed; continue to next option
            } catch (_: SecurityException) {
                // Non-exported activity; continue to next option
            }
        }
        channel.onDeviceComponent?.let { (pkg, cls) ->
            val intent = Intent().apply {
                component = ComponentName(pkg, cls)
                putExtra(Intent.EXTRA_SUBJECT, issueTitle)
                putExtra(Intent.EXTRA_TEXT, reportText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // App not installed
            } catch (_: SecurityException) {
                // Activity not exported on this OS version
            }
        }
        return false
    }
}
