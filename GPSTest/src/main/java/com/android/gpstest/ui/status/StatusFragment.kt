/*
 * Copyright (C) 2008-2021 The Android Open Source Project,
 * Sean J. Barbeau (sjbarbeau@gmail.com)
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

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.MenuItemCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.data.OsnmaRepository
import com.android.gpstest.library.ui.SignalInfoViewModel
import com.android.gpstest.library.util.PreferenceUtil.darkTheme
import com.android.gpstest.ui.theme.AppTheme
import com.android.gpstest.util.UIUtils.isStatusLayoutNew
import com.android.gpstest.util.UIUtils.setStatusLayoutSeen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import javax.inject.Inject

@AndroidEntryPoint
class StatusFragment : Fragment() {

    @Inject
    lateinit var osnmaRepository: OsnmaRepository

    /** Closes the open signal details of the grouped list */
    private val closeDetails = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * False while Map, Sky or Accuracy is shown: MainActivity only hides this fragment then, so
     * it stays resumed
     */
    private val visible = mutableStateOf(true)

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val viewModel: SignalInfoViewModel by activityViewModels()
        visible.value = !isHidden
        return ComposeView(requireContext()).apply {
            // Dispose the Composition when the view's LifecycleOwner is destroyed
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppTheme(
                    // TODO - add "system dark setting" as an option in preferences - Issue #277
                    darkTheme = darkTheme(app, prefs)
                ) {
                    StatusScreen(viewModel, osnmaRepository.state, closeDetails, visible.value)
                }
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        visible.value = !hidden
        if (hidden) {
            // The user switched to another screen - close the signal details
            closeDetails.tryEmit(Unit)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.status_menu, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        // A dot on the sort icon until the sort dialog with the new layout choice was opened once
        menu.findItem(R.id.sort_sats)?.let { item ->
            val isNew = isStatusLayoutNew()
            item.setIcon(if (isNew) R.drawable.ic_action_sort_badged else R.drawable.ic_action_sort)
            MenuItemCompat.setContentDescription(
                item,
                getString(
                    if (isNew) R.string.menu_option_sort_by_new_layout
                    else R.string.menu_option_sort_by_content_description
                )
            )
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val id = item.itemId
        if (id == R.id.sort_sats) {
            // Layout and sort order in one dialog. Not twice, e.g. after two quick taps
            if (childFragmentManager.findFragmentByTag(StatusSortDialog.TAG) == null) {
                StatusSortDialog().showNow(childFragmentManager, StatusSortDialog.TAG)
            }
            // The dot on the icon goes away
            setStatusLayoutSeen()
            requireActivity().invalidateOptionsMenu()
        }
        return false
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        setHasOptionsMenu(true)
    }
}