/*
 * Copyright (C) 2015-2018 University of South  Florida, Sean J. Barbeau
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
package com.android.gpstest.util

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import com.android.gpstest.Application
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.io.CsvFileLogger
import com.android.gpstest.io.JsonFileLogger
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.util.IOUtils
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.LocationUtils
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.ui.GnssFilterDialog
import com.android.gpstest.ui.HelpActivity
import com.android.gpstest.ui.share.ShareDialogFragment
import com.android.gpstest.ui.share.ShareDialogFragment.Companion.KEY_ALTERNATE_FILE_URI
import com.android.gpstest.ui.share.ShareDialogFragment.Companion.KEY_LOCATION
import com.android.gpstest.ui.share.ShareDialogFragment.Companion.KEY_LOGGING_ENABLED
import com.android.gpstest.ui.share.ShareDialogFragment.Companion.KEY_LOG_FILES
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.radiobutton.MaterialRadioButton
import java.io.File

/**
 * Utilities for processing user inteface elements
 */
internal object UIUtils {
    /**
     * Tests to see if the provided text latitude, longitude, and altitude values are valid, and if
     * not shows an error dialog and returns false, or if yes then returns true
     * @param activity
     * @param lat latitude to validate
     * @param lon longitude to validate
     * @param alt altitude to validate
     * @return true if the latitude, longitude, and latitude are valid, false if any of them are not
     */
    @JvmStatic
    fun isValidLocationWithErrorDialog(
        activity: AppCompatActivity,
        lat: String?,
        lon: String?,
        alt: String?
    ): Boolean {
        val dialogTitle = app.getString(R.string.ground_truth_invalid_location_title)
        val dialogMessage: String
        if (!LocationUtils.isValidLatitude(lat)) {
            dialogMessage = app.getString(R.string.ground_truth_invalid_lat)
            showLocationErrorDialog(activity, dialogTitle, dialogMessage)
            return false
        }
        if (!LocationUtils.isValidLongitude(lon)) {
            dialogMessage = app.getString(R.string.ground_truth_invalid_long)
            showLocationErrorDialog(activity, dialogTitle, dialogMessage)
            return false
        }
        if (!TextUtils.isEmpty(alt) && !LocationUtils.isValidAltitude(alt)) {
            dialogMessage = app.getString(R.string.ground_truth_invalid_alt)
            showLocationErrorDialog(activity, dialogTitle, dialogMessage)
            return false
        }
        return true
    }

    /**
     * Shows an error dialog for an incorrectly entered latitude, longitude, or altitude
     * @param activity
     * @param title title of the error dialog
     * @param message message body of the error dialog
     */
    private fun showLocationErrorDialog(
        activity: AppCompatActivity,
        title: String,
        message: String
    ) {
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.ok) { dialog: DialogInterface?, id: Int -> }
            .create()
            .show()
    }

    @JvmStatic
    fun createQrCodeDialog(activity: AppCompatActivity): Dialog {
        val view = activity.layoutInflater.inflate(R.layout.qr_code_instructions, null)
        val neverShowDialog = view.findViewById<CheckBox>(R.id.qr_code_never_show_again)
        neverShowDialog.setOnCheckedChangeListener { compoundButton: CompoundButton?, isChecked: Boolean ->
            // Save the preference
            PreferenceUtils.saveBoolean(
                app.getString(R.string.pref_key_never_show_qr_code_instructions),
                isChecked,
                Application.prefs
            )
        }
        val builder = AlertDialog.Builder(activity)
            .setTitle(R.string.qr_code_instructions_title)
            .setCancelable(false)
            .setView(view)
            .setPositiveButton(
                R.string.ok
            ) { dialog: DialogInterface?, which: Int -> IOUtils.openQrCodeReader(activity) }
            .setNegativeButton(
                R.string.not_now
            ) { dialog: DialogInterface?, which: Int -> }
        return builder.create()
    }

    /**
     * Creates a dialog for sharing location and files
     *
     * @param activity
     * @param location
     * @param loggingEnabled true if logging is enabled, false if it is not
     * @param csvFileLogger the file logger being used to log files
     * @param alternateFileUri The URI for a file if a file other than the one current used by the FileLogger should be used (e.g., one previously picked from the folder browse button), or null if no alternate file is chosen and the file from the file logger should be shared.
     * @return a dialog for sharing location and files
     */
    fun showShareFragmentDialog(
        activity: AppCompatActivity, location: Location?,
        loggingEnabled: Boolean, csvFileLogger: CsvFileLogger?,
        jsonFileLogger: JsonFileLogger?, alternateFileUri: Uri?
    ) {
        val files = ArrayList<File>(2)
        if (csvFileLogger != null && csvFileLogger.file != null) {
            files.add(csvFileLogger.file)
        }
        if (jsonFileLogger != null && jsonFileLogger.file != null) {
            files.add(jsonFileLogger.file)
        }
        val fm = activity.supportFragmentManager
        val dialog = ShareDialogFragment()
        val shareListener: ShareDialogFragment.Listener = object : ShareDialogFragment.Listener {
            override fun onLogFileSent() {
                csvFileLogger?.close()
                jsonFileLogger?.close()
            }

            override fun onFileBrowse() {
                dialog.dismiss()
            }
        }
        dialog.setListener(shareListener)
        dialog.arguments =
            createBundleForShareDialog(location, loggingEnabled, files, alternateFileUri)
        dialog.show(fm, ShareDialogFragment.TAG)
    }

    /**
     * Creates a bundle out of the provided variables for passing between fragments
     * @param location
     * @param loggingEnabled
     * @param files
     * @param alternateFileUri
     * @return a bundle out of the provided variables for passing between fragments
     */
    private fun createBundleForShareDialog(
        location: Location?,
        loggingEnabled: Boolean,
        files: ArrayList<File>,
        alternateFileUri: Uri?
    ): Bundle {
        val bundle = Bundle()
        bundle.putParcelable(KEY_LOCATION, location)
        bundle.putBoolean(KEY_LOGGING_ENABLED, loggingEnabled)
        bundle.putSerializable(KEY_LOG_FILES, files)
        bundle.putParcelable(KEY_ALTERNATE_FILE_URI, alternateFileUri)
        return bundle
    }

    fun createHelpDialog(activity: Activity): Dialog {
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(R.string.title_help)
        val options = R.array.main_help_options
        builder.setItems(
            options
        ) { dialog: DialogInterface?, which: Int ->
            when (which) {
                0 -> activity.showDialog(
                    LibUIUtils.WHATSNEW_DIALOG
                )
                1 -> activity.startActivity(Intent(activity, HelpActivity::class.java))
            }
        }
        return builder.create()
    }

    fun createWhatsNewDialog(activity: Activity): Dialog {
        val textView = activity.layoutInflater.inflate(R.layout.whats_new_dialog, null) as TextView
        textView.setText(R.string.main_help_whatsnew)
        val builder = AlertDialog.Builder(activity)
        builder.setTitle(R.string.main_help_whatsnew_title)
        builder.setIcon(R.mipmap.ic_launcher)
        builder.setView(textView)
        builder.setNeutralButton(
            R.string.main_help_close
        ) { _: DialogInterface?, _: Int -> activity.dismissDialog(LibUIUtils.WHATSNEW_DIALOG) }
        return builder.create()
    }

    fun showFilterDialog(activity: FragmentActivity) {
        val gnssTypes = GnssType.values()
        val len = gnssTypes.size
        val filter = PreferenceUtils.gnssFilter(app, prefs)
        val items = arrayOfNulls<String>(len)
        val checks = BooleanArray(len)

        // For each GnssType, if it is in the enabled list, mark it as checked.
        for (i in 0 until len) {
            val gnssType = gnssTypes[i]
            items[i] = LibUIUtils.getGnssDisplayName(app, gnssType)
            if (filter.contains(gnssType)) {
                checks[i] = true
            }
        }

        // Arguments
        val args = Bundle()
        args.putStringArray(GnssFilterDialog.ITEMS, items)
        args.putBooleanArray(GnssFilterDialog.CHECKS, checks)
        val frag = GnssFilterDialog()
        frag.arguments = args
        frag.show(activity.supportFragmentManager, ".GnssFilterDialog")
    }

    /** True if the user chose the classic one-row-per-signal table on the Status screen */
    fun isClassicStatusList(): Boolean {
        return prefs.getBoolean(
            app.getString(R.string.pref_key_classic_status_list),
            app.resources.getBoolean(R.bool.classic_status_list_default)
        )
    }

    /** True until the user opened the Status sort dialog with the layout choice once */
    fun isStatusLayoutNew(): Boolean {
        return !prefs.getBoolean(app.getString(R.string.pref_key_status_layout_seen), false)
    }

    /**
     * Sort dialog of the Status screen, with the layout of the satellite list on top:
     *
     * - "All signals": the classic table, one row per signal, with its 7 sort orders
     *   ([R.array.sort_sats], saved like before via [LibUIUtils.setSortByClause])
     * - "By satellite": one row per satellite, grouped by constellation, with the orders within
     *   each constellation ([R.array.sort_sats_grouped], saved as [R.string.pref_key_grouped_sat_sort])
     *
     * Switching the layout takes effect right away (the list behind the dialog changes) and shows
     * the sort options of that layout; the dialog stays open, so a sort order can still be picked.
     * Picking a sort order saves it and closes the dialog, as before. Opening the dialog also
     * marks the layout choice as seen, which removes the dot from the sort icon.
     *
     * @param onShown called after the dialog was opened, e.g. to refresh the sort icon
     */
    fun showStatusSortDialog(activity: FragmentActivity, onShown: () -> Unit = {}) {
        // Inflate with the dialog's themed context, not the activity: in the dark theme the dialog
        // theme lightens colorPrimary (AppTheme.Dark.AlertDialog), which the headings, the layout
        // buttons and the radio buttons use. With the activity's context they'd stay dark indigo
        // on the dark dialog background.
        val builder = AlertDialog.Builder(activity)
        val dialogContext = builder.context
        val view = LayoutInflater.from(dialogContext).inflate(R.layout.dialog_status_sort, null)
        val layoutGroup: MaterialButtonToggleGroup = view.findViewById(R.id.status_layout_group)
        val hint: TextView = view.findViewById(R.id.status_layout_hint)
        val sortHeading: TextView = view.findViewById(R.id.status_sort_heading)
        val options: RadioGroup = view.findViewById(R.id.status_sort_options)
        val classicKey = app.getString(R.string.pref_key_classic_status_list)
        val groupedKey = app.getString(R.string.pref_key_grouped_sat_sort)

        val dialog = builder
            .setTitle(R.string.menu_option_sort_by)
            .setView(view)
            .create()

        // Fills in the hint and the sort options of a layout, with the saved order checked
        fun showLayout(classic: Boolean) {
            hint.setText(
                if (classic) R.string.status_layout_signals_hint
                else R.string.status_layout_satellites_hint
            )
            sortHeading.setText(
                if (classic) R.string.status_sort_order
                else R.string.status_sort_within_constellation
            )
            val labels = activity.resources.getStringArray(
                if (classic) R.array.sort_sats else R.array.sort_sats_grouped
            )
            val checked = if (classic) {
                PreferenceUtils.getSatSortOrderFromPreferences(app, prefs)
            } else {
                prefs.getInt(groupedKey, 0)
            }
            options.removeAllViews()
            labels.forEachIndexed { index, label ->
                val button = MaterialRadioButton(dialogContext).apply {
                    id = View.generateViewId()
                    text = label
                    minHeight = (48 * activity.resources.displayMetrics.density).toInt()
                    // A click (not a checked change) saves and closes, so tapping the order that
                    // is already selected closes the dialog too, like the classic list dialog
                    setOnClickListener {
                        if (classic) {
                            LibUIUtils.setSortByClause(app, index, prefs)
                        } else {
                            prefs.edit { putInt(groupedKey, index) }
                        }
                        dialog.dismiss()
                    }
                }
                options.addView(button)
                if (index == checked) options.check(button.id)
            }
        }

        val classicNow = isClassicStatusList()
        layoutGroup.check(
            if (classicNow) R.id.status_layout_signals else R.id.status_layout_satellites
        )
        showLayout(classicNow)
        layoutGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val classic = checkedId == R.id.status_layout_signals
            // The Status screen follows this preference right away
            prefs.edit { putBoolean(classicKey, classic) }
            showLayout(classic)
        }

        prefs.edit { putBoolean(app.getString(R.string.pref_key_status_layout_seen), true) }
        dialog.setOwnerActivity(activity)
        dialog.show()
        onShown()
    }
}