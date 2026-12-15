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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.android.gpstest.R
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.osnma.IssueResult
import com.android.gpstest.library.osnma.IssueState
import com.android.gpstest.library.osnma.KnownIssue
import com.android.gpstest.library.osnma.KnownIssues
import kotlinx.coroutines.flow.StateFlow
import java.text.DateFormat
import java.util.Date

/**
 * The list of [KnownIssue]s with their state on this phone: an introduction, the phone and its
 * Android build (so a screenshot is ready for an issue report), then one card per issue.
 */
@Composable
fun KnownIssuesScreen(osnmaState: StateFlow<OsnmaUiState>) {
    val state: OsnmaUiState by osnmaState.collectAsState()
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            Text(
                text = stringResource(R.string.known_issues_intro),
                fontSize = 14.sp,
                // Outside a card there's no content color from the theme: without this, the text
                // is black, unreadable in the dark theme
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier
                    .alpha(0.8f)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            )
        }
        if (!state.enabled) {
            item {
                Text(
                    text = stringResource(R.string.known_issues_osnma_off),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    // Outside a card, like the intro: readable in the dark theme too
                    color = MaterialTheme.colors.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
        item { DeviceCard(state) }
        item {
            Text(
                text = stringResource(R.string.known_issues_section_galileo).uppercase(),
                fontSize = 12.sp,
                letterSpacing = 1.sp,
                color = accentText,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp)
            )
        }
        items(KnownIssue.values().toList()) { issue ->
            IssueCard(issue, state.knownIssueResults[issue], state)
        }
        item {
            Text(
                text = stringResource(R.string.known_issues_footer),
                fontSize = 13.sp,
                color = MaterialTheme.colors.onSurface,
                modifier = Modifier
                    .alpha(0.7f)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
            )
        }
    }
}

/** Phone, Android version and build, and since when the results of this build are collected */
@Composable
private fun DeviceCard(state: OsnmaUiState) {
    val since = state.knownIssuesHistory.buildSinceMillis
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            DeviceRow(R.string.known_issues_phone, "${Build.MANUFACTURER} ${Build.MODEL}")
            DeviceRow(
                R.string.known_issues_android,
                stringResource(R.string.known_issues_android_value, Build.VERSION.RELEASE, Build.ID)
            )
            if (since > 0) {
                DeviceRow(
                    R.string.known_issues_checked_since,
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(since))
                )
            }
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

/**
 * One issue: title and state, what it means, the evidence from this session (or what earlier
 * sessions found), and the link to the Google issue
 */
@Composable
private fun IssueCard(issue: KnownIssue, session: IssueResult?, state: OsnmaUiState) {
    val context = LocalContext.current
    val shown = state.knownIssuesHistory.stateOf(issue, session)
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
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
                text = evidence(issue, session, shown),
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.alpha(0.7f)
            )
            Text(
                text = stringResource(R.string.known_issues_google_issue, issue.googleIssue),
                fontSize = 13.sp,
                color = accentText,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { openIssue(context, issue.url) }
            )
        }
    }
}

/**
 * The section title and the links to the Google issues. The app's primary color (a dark indigo) is
 * the same in the dark theme, where it's hard to read on the dark background, so a light indigo
 * there instead.
 */
private val accentText: Color
    @Composable get() = if (MaterialTheme.colors.isLight) MaterialTheme.colors.primary else Color(0xFF9FA8DA)

/** The state as a small label with white text */
@Composable
private fun StateChip(state: IssueState) {
    val (text, color) = when (state) {
        IssueState.DETECTED -> R.string.known_issues_state_detected to Color(0xFFD32F2F)
        IssueState.NOT_SEEN -> R.string.known_issues_state_not_seen to Color(0xFF388E3C)
        IssueState.SEEN_BEFORE_UPDATE ->
            R.string.known_issues_state_seen_before_update to Color(0xFFEF6C00)
        IssueState.NOT_CHECKED -> R.string.known_issues_state_not_checked to Color(0xFF757575)
    }
    Text(
        text = stringResource(text).uppercase(),
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/**
 * What the shown state is based on: this session's counts where it decided, otherwise which
 * earlier session did
 */
@Composable
private fun evidence(issue: KnownIssue, session: IssueResult?, shown: IssueState): String {
    val checked = session?.checked ?: 0
    val found = session?.found ?: 0
    // This session decided: show its counts
    if (session != null && session.state == shown) {
        return when (shown) {
            IssueState.DETECTED -> when (issue) {
                KnownIssue.SHIFTED_LAYOUT ->
                    stringResource(R.string.known_issues_evidence_shifted, checked)
                KnownIssue.MISSING_PAGES ->
                    stringResource(R.string.known_issues_evidence_subframes, found, checked)
                KnownIssue.REPEATED_PAGES ->
                    stringResource(R.string.known_issues_evidence_repeated, found, checked)
                KnownIssue.LAST_PAGE_NEXT_SUBFRAME ->
                    stringResource(R.string.known_issues_evidence_last_pages, found, checked)
                KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES ->
                    stringResource(R.string.known_issues_evidence_ids_wrong, found, checked)
            }
            IssueState.NOT_SEEN -> when (issue) {
                KnownIssue.SHIFTED_LAYOUT ->
                    stringResource(R.string.known_issues_evidence_layout_ok, checked)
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
            }
            // Not checked: not possible on this phone, or not enough data yet
            else -> if (session.notPossible) {
                stringResource(R.string.known_issues_evidence_not_possible_ids)
            } else {
                stringResource(R.string.known_issues_evidence_not_checked)
            }
        }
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
    KnownIssue.MISSING_PAGES -> R.string.known_issue_missing_title
    KnownIssue.REPEATED_PAGES -> R.string.known_issue_repeated_title
    KnownIssue.LAST_PAGE_NEXT_SUBFRAME -> R.string.known_issue_last_page_title
    KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES -> R.string.known_issue_ids_title
}

@StringRes
private fun descriptionOf(issue: KnownIssue): Int = when (issue) {
    KnownIssue.SHIFTED_LAYOUT -> R.string.known_issue_shifted_description
    KnownIssue.MISSING_PAGES -> R.string.known_issue_missing_description
    KnownIssue.REPEATED_PAGES -> R.string.known_issue_repeated_description
    KnownIssue.LAST_PAGE_NEXT_SUBFRAME -> R.string.known_issue_last_page_description
    KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES -> R.string.known_issue_ids_description
}

/**
 * Opens a Google issue in the browser. Some phones have no app for web links (e.g. without a
 * browser, or with it disabled by a work profile): then a short message instead of a crash.
 */
private fun openIssue(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.known_issues_no_browser, Toast.LENGTH_LONG).show()
    }
}
