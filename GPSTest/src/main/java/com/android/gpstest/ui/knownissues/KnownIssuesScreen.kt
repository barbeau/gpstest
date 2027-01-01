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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.android.gpstest.R
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.osnma.InavLayout
import com.android.gpstest.library.osnma.IssueResult
import com.android.gpstest.library.osnma.IssueState
import com.android.gpstest.library.osnma.IssueTracker
import com.android.gpstest.library.osnma.KnownIssue
import com.android.gpstest.library.osnma.KnownIssues
import com.android.gpstest.library.osnma.KnownIssuesHistory
import com.android.gpstest.ui.components.Card
import com.android.gpstest.ui.components.ChipColors
import com.android.gpstest.ui.components.StatusChip
import kotlinx.coroutines.flow.StateFlow
import java.text.DateFormat
import java.util.Date

/**
 * The list of [KnownIssue]s with their state on this phone: an introduction, the phone and its
 * Android build (so a screenshot is ready for an issue report), then one card per issue.
 *
 * [osnmaState] changes every second while GNSS runs, so the cards only get the parts they show:
 * Compose then skips the ones whose parts didn't change.
 *
 * @param onOpenSettings opens Settings, from the notice that Galileo OSNMA is turned off
 */
@Composable
fun KnownIssuesScreen(osnmaState: StateFlow<OsnmaUiState>, onOpenSettings: () -> Unit) {
    val state: OsnmaUiState by osnmaState.collectAsState()
    // Outside a card there's no content color from the theme: without a color, the text is black,
    // unreadable in the dark theme
    val onSurface = MaterialTheme.colors.onSurface
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            Text(
                text = stringResource(R.string.known_issues_intro),
                fontSize = 14.sp,
                color = onSurface.copy(alpha = 0.8f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        if (!state.enabled) {
            item { OsnmaOffCard(onOpenSettings) }
        }
        item { DeviceCard(state.knownIssuesHistory.buildSinceMillis) }
        for ((title, issues) in SECTIONS) {
            item {
                Text(
                    text = stringResource(title).uppercase(),
                    fontSize = 12.sp,
                    letterSpacing = 1.sp,
                    color = accentText,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp)
                )
            }
            items(issues, key = { it.name }) { issue ->
                IssueCard(
                    issue,
                    state.knownIssueResults[issue],
                    state.knownIssuesHistory,
                    state.dataLayout
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.known_issues_footer),
                fontSize = 13.sp,
                color = onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
            )
        }
    }
}

/** The issues by the messages they're about, with the title of the section */
private val SECTIONS = listOf(
    R.string.known_issues_section_galileo to KnownIssue.entries.filter { it.galileo },
    R.string.known_issues_section_other to KnownIssue.entries.filterNot { it.galileo }
)

/** Notice that Galileo OSNMA, which runs the checks, is turned off; tapping it opens Settings */
@Composable
private fun OsnmaOffCard(onOpenSettings: () -> Unit) {
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onOpenSettings)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.known_issues_osnma_off),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.known_issues_open_settings),
                fontSize = 13.sp,
                color = accentText,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * Phone, Android version and build, and since when the results of this build are collected
 * ([buildSinceMillis], 0 if not known yet)
 */
@Composable
private fun DeviceCard(buildSinceMillis: Long) {
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            DeviceRow(R.string.known_issues_phone, "${Build.MANUFACTURER} ${Build.MODEL}")
            DeviceRow(
                R.string.known_issues_android,
                stringResource(R.string.known_issues_android_value, Build.VERSION.RELEASE, Build.ID)
            )
            if (buildSinceMillis > 0) {
                DeviceRow(
                    R.string.known_issues_checked_since,
                    remember(buildSinceMillis) {
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(buildSinceMillis))
                    }
                )
            }
        }
    }
}

/** A line about the phone, also on the GNSS capabilities screen */
@Composable
internal fun DeviceRow(@StringRes label: Int, value: String) {
    Row(modifier = Modifier.padding(vertical = 1.dp)) {
        Text(
            text = stringResource(label),
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier
                .widthIn(min = 110.dp)
                // Keeps long labels (translations, large fonts) apart from the value
                .padding(end = 8.dp)
        )
        Text(text = value, fontSize = 14.sp)
    }
}

/**
 * One issue: title and state, what it means, the evidence from this session (or what earlier
 * sessions found), and the link to the reported issue
 *
 * @param session what this session found out about the issue
 * @param history what earlier sessions found out
 * @param dataLayout the detected layout of the Galileo pages, for the evidence of the layout issues
 */
@Composable
private fun IssueCard(
    issue: KnownIssue,
    session: IssueResult?,
    history: KnownIssuesHistory,
    dataLayout: InavLayout?
) {
    val context = LocalContext.current
    val shown = history.stateOf(issue, session)
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        // Less space at the bottom: the link's touch target already has some
        Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(titleOf(issue)),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StateChip(shown)
            }
            Text(
                text = stringResource(descriptionOf(issue)),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
            )
            Text(
                text = evidence(issue, session, shown, dataLayout),
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f)
            )
            // At least 48 dp high, the minimum size of a touch target
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .clickable(role = Role.Button) { openIssue(context, issue.url) }
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(
                        when (issue.tracker) {
                            IssueTracker.GOOGLE -> R.string.known_issues_google_issue
                            IssueTracker.GPSTEST -> R.string.known_issues_gpstest_issue
                        },
                        issue.issueNumber
                    ),
                    fontSize = 13.sp,
                    color = accentText
                )
            }
        }
    }
}

/**
 * The section titles and links, also on the GNSS capabilities screen. The app's primary color (a dark indigo) is
 * the same in the dark theme, where it's hard to read on the dark background, so a light indigo
 * there instead.
 */
internal val accentText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) MaterialTheme.colors.primary else Color(0xFF9FA8DA)

/** The state of an issue, as the chips of the OSNMA card */
@Composable
private fun StateChip(state: IssueState) {
    val (text, color) = when (state) {
        IssueState.DETECTED -> R.string.known_issues_state_detected to ChipColors.Red
        IssueState.NOT_SEEN -> R.string.known_issues_state_not_seen to ChipColors.Green
        IssueState.SEEN_BEFORE_UPDATE ->
            R.string.known_issues_state_seen_before_update to ChipColors.Amber
        IssueState.NOT_CHECKED -> R.string.known_issues_state_not_checked to ChipColors.Gray
    }
    StatusChip(stringResource(text).uppercase(), color)
}

/**
 * What the shown state is based on: this session's counts where it decided, otherwise which
 * earlier session did
 */
@Composable
private fun evidence(
    issue: KnownIssue,
    session: IssueResult?,
    shown: IssueState,
    dataLayout: InavLayout?
): String {
    val checked = session?.checked ?: 0
    val found = session?.found ?: 0
    // This session decided: show its counts
    if (session != null && session.state == shown) {
        return when (shown) {
            IssueState.DETECTED -> when (issue) {
                KnownIssue.SHIFTED_LAYOUT ->
                    stringResource(R.string.known_issues_evidence_shifted, checked)
                KnownIssue.REPACKED_LAYOUT ->
                    stringResource(R.string.known_issues_evidence_repacked, checked)
                KnownIssue.MISSING_PAGES ->
                    stringResource(R.string.known_issues_evidence_subframes, found, checked)
                KnownIssue.REPEATED_PAGES ->
                    stringResource(R.string.known_issues_evidence_repeated, found, checked)
                KnownIssue.LAST_PAGE_NEXT_SUBFRAME ->
                    stringResource(R.string.known_issues_evidence_last_pages, found, checked)
                KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES ->
                    stringResource(R.string.known_issues_evidence_ids_wrong, found, checked)
                KnownIssue.FILLER_WORDS, KnownIssue.GPS_WORDS_CHANGED,
                KnownIssue.GPS_MESSAGE_IDS, KnownIssue.REPEATED_MESSAGES ->
                    stringResource(R.string.known_issues_evidence_messages, found, checked)
            }
            IssueState.NOT_SEEN -> when (issue) {
                // Ruled out also by the other layout issue: that's not the documented layout
                KnownIssue.SHIFTED_LAYOUT, KnownIssue.REPACKED_LAYOUT -> stringResource(
                    if (dataLayout == InavLayout.STANDARD) R.string.known_issues_evidence_layout_ok
                    else R.string.known_issues_evidence_pages,
                    checked
                )
                KnownIssue.MISSING_PAGES ->
                    stringResource(R.string.known_issues_evidence_subframes, found, checked)
                // Repeats below the threshold are counted, not claimed to be none
                KnownIssue.REPEATED_PAGES -> if (found > 0) {
                    stringResource(
                        R.string.known_issues_evidence_few_repeats,
                        found,
                        checked,
                        KnownIssues.MIN_REPEATS
                    )
                } else {
                    stringResource(R.string.known_issues_evidence_no_repeats, checked)
                }
                KnownIssue.LAST_PAGE_NEXT_SUBFRAME ->
                    stringResource(R.string.known_issues_evidence_last_pages_ok, checked)
                KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES ->
                    stringResource(R.string.known_issues_evidence_ids_ok, checked)
                KnownIssue.FILLER_WORDS, KnownIssue.GPS_WORDS_CHANGED,
                KnownIssue.GPS_MESSAGE_IDS, KnownIssue.REPEATED_MESSAGES ->
                    stringResource(R.string.known_issues_evidence_messages, found, checked)
            }
            // Not checked: not possible on this phone, or not enough data yet
            else -> if (session.notPossible) {
                stringResource(R.string.known_issues_evidence_not_possible_ids)
            } else {
                stringResource(R.string.known_issues_evidence_not_checked)
            }
        }
    }
    // Looks like missing pages now, but this build has already shown that it delivers them
    if (issue == KnownIssue.MISSING_PAGES && shown == IssueState.NOT_SEEN &&
        session?.state == IssueState.DETECTED
    ) {
        return stringResource(R.string.known_issues_evidence_subframes_reception, found, checked)
    }
    return when (shown) {
        IssueState.DETECTED, IssueState.NOT_SEEN ->
            stringResource(R.string.known_issues_evidence_earlier_session)
        IssueState.SEEN_BEFORE_UPDATE ->
            stringResource(R.string.known_issues_evidence_before_update)
        IssueState.NOT_CHECKED -> stringResource(R.string.known_issues_evidence_not_checked)
    }
}

@StringRes
private fun titleOf(issue: KnownIssue): Int = when (issue) {
    KnownIssue.SHIFTED_LAYOUT -> R.string.known_issue_shifted_title
    KnownIssue.REPACKED_LAYOUT -> R.string.known_issue_repacked_title
    KnownIssue.MISSING_PAGES -> R.string.known_issue_missing_title
    KnownIssue.REPEATED_PAGES -> R.string.known_issue_repeated_title
    KnownIssue.LAST_PAGE_NEXT_SUBFRAME -> R.string.known_issue_last_page_title
    KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES -> R.string.known_issue_ids_title
    KnownIssue.FILLER_WORDS -> R.string.known_issue_filler_title
    KnownIssue.GPS_WORDS_CHANGED -> R.string.known_issue_gps_words_title
    KnownIssue.GPS_MESSAGE_IDS -> R.string.known_issue_gps_ids_title
    KnownIssue.REPEATED_MESSAGES -> R.string.known_issue_repeated_other_title
}

@StringRes
private fun descriptionOf(issue: KnownIssue): Int = when (issue) {
    KnownIssue.SHIFTED_LAYOUT -> R.string.known_issue_shifted_description
    KnownIssue.REPACKED_LAYOUT -> R.string.known_issue_repacked_description
    KnownIssue.MISSING_PAGES -> R.string.known_issue_missing_description
    KnownIssue.REPEATED_PAGES -> R.string.known_issue_repeated_description
    KnownIssue.LAST_PAGE_NEXT_SUBFRAME -> R.string.known_issue_last_page_description
    KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES -> R.string.known_issue_ids_description
    KnownIssue.FILLER_WORDS -> R.string.known_issue_filler_description
    KnownIssue.GPS_WORDS_CHANGED -> R.string.known_issue_gps_words_description
    KnownIssue.GPS_MESSAGE_IDS -> R.string.known_issue_gps_ids_description
    KnownIssue.REPEATED_MESSAGES -> R.string.known_issue_repeated_other_description
}

/**
 * Opens a reported issue in the browser. Some phones have no app for web links (e.g. without a
 * browser, or with it disabled by a work profile): then a short message instead of a crash.
 */
private fun openIssue(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.known_issues_no_browser, Toast.LENGTH_LONG).show()
    }
}
