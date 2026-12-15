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
package com.android.gpstest.library.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.android.gpstest.library.osnma.KnownIssue
import com.android.gpstest.library.osnma.KnownIssuesHistory

/**
 * Keeps the [KnownIssuesHistory] in the shared preferences, so the "Known Android issues"
 * screen also shows what earlier sessions found. The results belong to the Android build
 * ([Build.FINGERPRINT]); after a system update they move to "seen before the update".
 */
object KnownIssuesStore {

    /**
     * Own preferences file for what was observed on this phone. Android backs up the default
     * preferences and copies them to a new phone; restored there, these results would show up as
     * "seen before the update" of a phone that never had them. So this file is excluded from
     * cloud backup and device transfer (GPSTest's res/xml/backup_rules.xml and
     * data_extraction_rules.xml).
     */
    const val PREFS_FILE = "device_observations"

    /** The preferences file of [PREFS_FILE], for [load] and [save] */
    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    private const val KEY_BUILD = "known_issues_build"
    private const val KEY_BUILD_SINCE = "known_issues_build_since"
    private const val KEY_DETECTED = "known_issues_detected"
    private const val KEY_NOT_SEEN = "known_issues_not_seen"
    private const val KEY_DETECTED_BEFORE = "known_issues_detected_before"

    /** The current Android build, which the results belong to */
    val currentBuild: String get() = Build.FINGERPRINT ?: ""

    /**
     * The stored history, moved to the current build if the phone was updated since (or on the
     * first start). A move is saved right away: otherwise it would only be saved once a result
     * changes, and until then every app start would move it again with a new "Results since"
     * time.
     */
    fun load(prefs: SharedPreferences): KnownIssuesHistory {
        val stored = KnownIssuesHistory(
            build = prefs.getString(KEY_BUILD, "") ?: "",
            buildSinceMillis = prefs.getLong(KEY_BUILD_SINCE, 0),
            detected = issues(prefs, KEY_DETECTED),
            notSeen = issues(prefs, KEY_NOT_SEEN),
            detectedBefore = issues(prefs, KEY_DETECTED_BEFORE)
        )
        val current = stored.forBuild(currentBuild, System.currentTimeMillis())
        if (current != stored) save(prefs, current)
        return current
    }

    fun save(prefs: SharedPreferences, history: KnownIssuesHistory) {
        prefs.edit()
            .putString(KEY_BUILD, history.build)
            .putLong(KEY_BUILD_SINCE, history.buildSinceMillis)
            .putStringSet(KEY_DETECTED, history.detected.mapTo(HashSet()) { it.name })
            .putStringSet(KEY_NOT_SEEN, history.notSeen.mapTo(HashSet()) { it.name })
            .putStringSet(KEY_DETECTED_BEFORE, history.detectedBefore.mapTo(HashSet()) { it.name })
            .apply()
    }

    // Names of issues no longer known (e.g. after a later version drops one) are skipped
    private fun issues(prefs: SharedPreferences, key: String): Set<KnownIssue> =
        prefs.getStringSet(key, emptySet()).orEmpty()
            .mapNotNullTo(HashSet()) { name -> KnownIssue.values().firstOrNull { it.name == name } }
}
