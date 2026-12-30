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

import android.annotation.SuppressLint
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.fragment.app.DialogFragment
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.PreferenceUtils
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * Sort dialog of the Status screen, with the layout of the satellite list on top:
 *
 * - "All signals": the classic table, one row per signal, with its 7 sort orders
 *   ([R.array.sort_sats], saved like before via [LibUIUtils.setSortByClause])
 * - "By satellite": one row per satellite, grouped by constellation, with the orders within
 *   each constellation ([R.array.sort_sats_grouped], saved as [R.string.pref_key_grouped_sat_sort])
 *
 * Switching the layout takes effect right away (the list behind the dialog changes) and shows the
 * sort options of that layout; the dialog stays open, so a sort order can still be picked. Picking
 * a sort order saves it and closes the dialog, as before.
 *
 * A fragment, so the dialog stays open when the phone is rotated. It needs no state of its own:
 * everything it shows comes from the preferences.
 */
class StatusSortDialog : DialogFragment() {

    // The fragment's own inflater would create the dialog this function is creating
    @SuppressLint("UseGetLayoutInflater")
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        // Inflate with the dialog's themed context, not the activity: in the dark theme the dialog
        // theme lightens colorPrimary (AppTheme.Dark.AlertDialog), which the headings, the layout
        // buttons and the radio buttons use. With the activity's context they'd stay dark indigo
        // on the dark dialog background.
        val builder = AlertDialog.Builder(requireActivity())
        val view = LayoutInflater.from(builder.context).inflate(R.layout.dialog_status_sort, null)
        val layoutGroup: MaterialButtonToggleGroup = view.findViewById(R.id.status_layout_group)
        val classicKey = getString(R.string.pref_key_classic_status_list)
        val classicNow =
            prefs.getBoolean(classicKey, resources.getBoolean(R.bool.classic_status_list_default))

        layoutGroup.check(
            if (classicNow) R.id.status_layout_signals else R.id.status_layout_satellites
        )
        showLayout(view, classicNow)
        layoutGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val classic = checkedId == R.id.status_layout_signals
            // The Status screen follows this preference right away
            prefs.edit { putBoolean(classicKey, classic) }
            showLayout(view, classic)
        }
        return builder
            .setTitle(R.string.menu_option_sort_by)
            .setView(view)
            .create()
    }

    /** Fills in the hint and the sort options of a layout, with the saved order checked */
    private fun showLayout(view: View, classic: Boolean) {
        view.findViewById<TextView>(R.id.status_layout_hint).setText(
            if (classic) R.string.status_layout_signals_hint
            else R.string.status_layout_satellites_hint
        )
        view.findViewById<TextView>(R.id.status_sort_heading).setText(
            if (classic) R.string.status_sort_order
            else R.string.status_sort_within_constellation
        )
        val groupedKey = getString(R.string.pref_key_grouped_sat_sort)
        val checked = if (classic) {
            PreferenceUtils.getSatSortOrderFromPreferences(app, prefs)
        } else {
            // As the Status screen reads it, so an order that doesn't exist (any more) checks the
            // one the screen uses instead
            GroupedSortOrder.fromIndex(prefs.getInt(groupedKey, 0)).ordinal
        }
        val labels = resources.getStringArray(
            if (classic) R.array.sort_sats else R.array.sort_sats_grouped
        )
        val options: RadioGroup = view.findViewById(R.id.status_sort_options)
        options.removeAllViews()
        labels.forEachIndexed { index, label ->
            val button = MaterialRadioButton(view.context).apply {
                id = View.generateViewId()
                // The preferences say which one is checked. Without this, Android would also
                // restore it after a rotation, by the ID, which isn't the same button any more
                isSaveEnabled = false
                text = label
                minHeight = (48 * resources.displayMetrics.density).toInt()
                // A click (not a checked change) saves and closes, so tapping the order that is
                // already selected closes the dialog too, like the classic list dialog
                setOnClickListener {
                    if (classic) {
                        LibUIUtils.setSortByClause(app, index, prefs)
                    } else {
                        prefs.edit { putInt(groupedKey, index) }
                    }
                    dismiss()
                }
            }
            options.addView(button)
            if (index == checked) options.check(button.id)
        }
    }

    companion object {
        const val TAG = "StatusSortDialog"
    }
}
