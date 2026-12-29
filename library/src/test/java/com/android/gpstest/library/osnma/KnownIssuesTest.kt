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
package com.android.gpstest.library.osnma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "Known Android issues" checks: the thresholds, the history per Android build, and the
 * recorded phone logs, which must each show the issues they were reported for.
 */
class KnownIssuesTest {

    private fun state(issue: KnownIssue, checks: KnownIssueChecks) =
        KnownIssues.evaluate(issue, checks).state

    /** The checks of a recorded log, as the app would collect them */
    private fun checksOf(resource: String): KnownIssueChecks {
        val r = NavLogReplay.replay(resource)
        val stats = r.engine.status().statistics
        return KnownIssueChecks(
            // All pages received, including the repeats, as the app counts them
            pages = r.messages.toLong(),
            layout = r.layout.layout,
            pagesRepeated = r.assembler.repeated,
            subframeNumbersChecked = r.tracker.subframeNumbersChecked,
            subframeNumbersWrong = r.tracker.subframeNumbersWrong,
            lastPagesChecked = r.tracker.lastPagesChecked,
            subframeNumbersNext = r.tracker.subframeNumbersNext,
            subframesStarted = stats.subframesEnded,
            subframesComplete = stats.subframesCompletedCounted
        )
    }

    @Test
    fun noData_nothingChecked() {
        KnownIssues.evaluate(KnownIssueChecks()).values.forEach {
            assertEquals(IssueState.NOT_CHECKED, it.state)
        }
    }

    @Test
    fun layout_issues() {
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.SHIFTED_LAYOUT, KnownIssueChecks(pages = 50, layout = InavLayout.STANDARD)))
        assertEquals(IssueState.DETECTED, state(KnownIssue.SHIFTED_LAYOUT, KnownIssueChecks(pages = 50, layout = InavLayout.SHIFTED_4)))
        // Layout kept from before tracking stopped, but no pages in this session: no result of
        // this session (the screen shows the earlier sessions' result instead)
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.SHIFTED_LAYOUT, KnownIssueChecks(pages = 0, layout = InavLayout.SHIFTED_4)))
    }

    /** A phone has one layout: detecting one rules the other layout issue out */
    @Test
    fun layout_oneIssueRulesOutTheOther() {
        val pages = KnownIssueChecks(pages = 50)
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.REPACKED_LAYOUT, pages))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.REPACKED_LAYOUT, pages.copy(layout = InavLayout.STANDARD)))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.REPACKED_LAYOUT, pages.copy(layout = InavLayout.SHIFTED_4)))
        val repacked = pages.copy(layout = InavLayout.REPACKED_CRC_RECOVERED)
        assertEquals(IssueState.DETECTED, state(KnownIssue.REPACKED_LAYOUT, repacked))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.SHIFTED_LAYOUT, repacked))
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.REPACKED_LAYOUT, repacked.copy(pages = 0)))
    }

    @Test
    fun links_toTheRightTracker() {
        assertEquals("https://issuetracker.google.com/issues/580675649", KnownIssue.SHIFTED_LAYOUT.url)
        assertEquals("https://github.com/barbeau/gpstest/issues/910", KnownIssue.REPACKED_LAYOUT.url)
    }

    /** Unchanged results are the same objects, so the screen can skip their cards */
    @Test
    fun evaluate_reusesUnchangedResults() {
        val first = KnownIssues.evaluate(KnownIssueChecks(pages = 50, layout = InavLayout.STANDARD, subframesStarted = 9))
        val second = KnownIssues.evaluate(KnownIssueChecks(pages = 51, layout = InavLayout.STANDARD, subframesStarted = 9), first)
        assertSame(first[KnownIssue.MISSING_PAGES], second[KnownIssue.MISSING_PAGES])
        assertEquals(51L, second.getValue(KnownIssue.SHIFTED_LAYOUT).checked)
    }

    @Test
    fun repeats_needEnoughPagesOrRepeats() {
        val few = KnownIssueChecks(pages = 100)
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.REPEATED_PAGES, few))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.REPEATED_PAGES, few.copy(pages = 300)))
        // Two repeats: below the threshold, but counted, so the screen doesn't say "no repeats"
        val two = KnownIssues.evaluate(KnownIssue.REPEATED_PAGES, few.copy(pages = 300, pagesRepeated = 2))
        assertEquals(IssueState.NOT_SEEN, two.state)
        assertEquals(2L, two.found)
        assertEquals(IssueState.DETECTED, state(KnownIssue.REPEATED_PAGES, few.copy(pagesRepeated = 3)))
    }

    @Test
    fun subframeNumbers() {
        val good = KnownIssueChecks(subframeNumbersChecked = 40, lastPagesChecked = 12)
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, good))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.LAST_PAGE_NEXT_SUBFRAME, good))
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.LAST_PAGE_NEXT_SUBFRAME, good.copy(lastPagesChecked = 9)))
        val next = good.copy(subframeNumbersNext = 8)
        assertEquals(IssueState.DETECTED, state(KnownIssue.LAST_PAGE_NEXT_SUBFRAME, next))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, next))
        // IDs that aren't subframes: the next-number check means nothing then
        val wrong = good.copy(subframeNumbersWrong = 30, subframeNumbersNext = 5)
        assertEquals(IssueState.DETECTED, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, wrong))
        // Not just "not enough data": not possible on this phone
        val last = KnownIssues.evaluate(KnownIssue.LAST_PAGE_NEXT_SUBFRAME, wrong)
        assertEquals(IssueState.NOT_CHECKED, last.state)
        assertTrue(last.notPossible)
        assertFalse(KnownIssues.evaluate(KnownIssue.LAST_PAGE_NEXT_SUBFRAME, good.copy(lastPagesChecked = 9)).notPossible)
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, KnownIssueChecks(subframeNumbersChecked = 9)))
    }

    @Test
    fun subframeNumbers_sameRuleAsTimeTracker() {
        // 10 matching, 1 wrong: the tracker still uses the IDs, so they are subframe numbers
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, KnownIssueChecks(subframeNumbersChecked = 11, subframeNumbersWrong = 1)))
        // 9 matching, 1 wrong: the tracker ignores them
        assertEquals(IssueState.DETECTED, state(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES, KnownIssueChecks(subframeNumbersChecked = 10, subframeNumbersWrong = 1)))
    }

    @Test
    fun missingPages_fromCompleteShare() {
        assertEquals(IssueState.NOT_CHECKED, state(KnownIssue.MISSING_PAGES, KnownIssueChecks(subframesStarted = 9)))
        assertEquals(IssueState.DETECTED, state(KnownIssue.MISSING_PAGES, KnownIssueChecks(subframesStarted = 10, subframesComplete = 4)))
        assertEquals(IssueState.NOT_SEEN, state(KnownIssue.MISSING_PAGES, KnownIssueChecks(subframesStarted = 10, subframesComplete = 5)))
    }

    /** Results stay per build; after an update they're "seen before the update" until seen again */
    @Test
    fun history_perBuild() {
        val detected = mapOf(KnownIssue.SHIFTED_LAYOUT to IssueResult(IssueState.DETECTED, 10, 10))
        val notSeen = mapOf(KnownIssue.REPEATED_PAGES to IssueResult(IssueState.NOT_SEEN, 500))
        var h = KnownIssuesHistory().forBuild("A", 1).record(detected).record(notSeen)
        assertEquals(IssueState.DETECTED, h.stateOf(KnownIssue.SHIFTED_LAYOUT, null))
        assertEquals(IssueState.NOT_SEEN, h.stateOf(KnownIssue.REPEATED_PAGES, null))
        assertEquals(IssueState.NOT_CHECKED, h.stateOf(KnownIssue.MISSING_PAGES, null))
        // Same build again: unchanged
        assertEquals(h, h.forBuild("A", 2))
        // System update
        h = h.forBuild("B", 3)
        assertEquals(3L, h.buildSinceMillis)
        assertEquals(IssueState.SEEN_BEFORE_UPDATE, h.stateOf(KnownIssue.SHIFTED_LAYOUT, null))
        assertEquals(IssueState.NOT_CHECKED, h.stateOf(KnownIssue.REPEATED_PAGES, null))
        // Ruled out on the new build: the update fixed it
        val fixed = mapOf(KnownIssue.SHIFTED_LAYOUT to IssueResult(IssueState.NOT_SEEN, 10))
        h = h.record(fixed)
        assertEquals(IssueState.NOT_SEEN, h.stateOf(KnownIssue.SHIFTED_LAYOUT, null))
        // Seen once on a build, it stays detected there
        h = h.record(detected).record(fixed)
        assertEquals(IssueState.DETECTED, h.stateOf(KnownIssue.SHIFTED_LAYOUT, null))
    }

    /**
     * Missing pages can be poor reception: one session with enough complete subframes proves that
     * this build delivers them, before or after a session that looked like the issue
     */
    @Test
    fun history_missingPagesRuledOutByGoodReception() {
        val indoors = mapOf(KnownIssue.MISSING_PAGES to IssueResult(IssueState.DETECTED, 10, 2))
        val outdoors = mapOf(KnownIssue.MISSING_PAGES to IssueResult(IssueState.NOT_SEEN, 10, 10))
        var h = KnownIssuesHistory().forBuild("A", 1).record(indoors)
        assertEquals(IssueState.DETECTED, h.stateOf(KnownIssue.MISSING_PAGES, null))
        // Shown right away, and kept
        assertEquals(IssueState.NOT_SEEN, h.stateOf(KnownIssue.MISSING_PAGES, outdoors.getValue(KnownIssue.MISSING_PAGES)))
        h = h.record(outdoors)
        assertEquals(IssueState.NOT_SEEN, h.stateOf(KnownIssue.MISSING_PAGES, null))
        // Indoors again: still ruled out, and not "seen before" after the next update
        h = h.record(indoors)
        assertEquals(IssueState.NOT_SEEN, h.stateOf(KnownIssue.MISSING_PAGES, indoors.getValue(KnownIssue.MISSING_PAGES)))
        assertEquals(IssueState.NOT_CHECKED, h.forBuild("B", 2).stateOf(KnownIssue.MISSING_PAGES, null))
    }

    @Test
    fun pixel8ProLog_shiftedLayout() {
        val r = KnownIssues.evaluate(checksOf("/osnma/pixel8pro_gal_inav.txt"))
        assertEquals(IssueState.DETECTED, r.getValue(KnownIssue.SHIFTED_LAYOUT).state)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.REPEATED_PAGES).state)
    }

    @Test
    fun pixel10ProXlLog_idsNotSubframes() {
        val r = KnownIssues.evaluate(checksOf("/osnma/pixel10proxl_gal_inav.txt"))
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.SHIFTED_LAYOUT).state)
        assertEquals(IssueState.DETECTED, r.getValue(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES).state)
        assertEquals(IssueState.NOT_CHECKED, r.getValue(KnownIssue.LAST_PAGE_NEXT_SUBFRAME).state)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.REPEATED_PAGES).state)
    }

    @Test
    fun pixel11ProLog_repeatsAndNextNumber() {
        val r = KnownIssues.evaluate(checksOf("/osnma/pixel11pro_gal_inav.txt"))
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.SHIFTED_LAYOUT).state)
        val repeated = r.getValue(KnownIssue.REPEATED_PAGES)
        assertEquals(IssueState.DETECTED, repeated.state)
        // More than half of the messages are repeats, but never more than there are messages
        assertTrue("${repeated.found} of ${repeated.checked}", repeated.found <= repeated.checked)
        assertEquals(IssueState.DETECTED, r.getValue(KnownIssue.LAST_PAGE_NEXT_SUBFRAME).state)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES).state)
    }

    @Test
    fun pocoM4Pro5gLog_repackedLayout() {
        val r = KnownIssues.evaluate(checksOf("/osnma/pocom4pro5g_gal_inav.txt"))
        assertEquals(IssueState.DETECTED, r.getValue(KnownIssue.REPACKED_LAYOUT).state)
        assertEquals(449L, r.getValue(KnownIssue.REPACKED_LAYOUT).checked)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.SHIFTED_LAYOUT).state)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.REPEATED_PAGES).state)
        assertEquals(IssueState.NOT_SEEN, r.getValue(KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES).state)
        // It gives the next subframe's number to the last two pages of a subframe
        assertEquals(IssueState.DETECTED, r.getValue(KnownIssue.LAST_PAGE_NEXT_SUBFRAME).state)
    }

    /**
     * Subframes still being received aren't counted as missing pages: an incomplete subframe only
     * counts once the newest page time is [PageStore.ENDED_ALLOWANCE_SECONDS] past its end, so
     * late last pages still count. The first, partial subframe isn't counted.
     */
    @Test
    fun subframesInProgressAreNotMissing() {
        val store = PageStore()
        val osnma = ByteArray(5)
        // Page p of a subframe is sent 2p seconds after its start
        fun send(svn: Int, subframe: Gst, pages: IntRange) =
            pages.forEach { store.store(svn, subframe.addSeconds(2 * it), osnma) }

        val first = Gst(1420, 3600)
        // First subframe: tracking started part way through, not counted at all
        send(11, first, 7..14)
        assertEquals(0L, store.started)
        assertEquals(0L, store.inProgress(first.addSeconds(28)))

        // Second subframe: satellite 11 complete, satellite 12 still being received
        val second = first.addSubframes(1)
        send(11, second, 0..14)
        send(12, second, 0..13)
        assertEquals(2L, store.started)
        assertEquals(1L, store.inProgress(second.addSeconds(28)))

        // Satellite 11's first page of the third subframe arrives before satellite 12's last
        // page of the second one: that one may still come, so it's still in progress
        val third = first.addSubframes(2)
        send(11, third, 0..0)
        assertEquals(3L, store.started)
        assertEquals(2L, store.inProgress(third))
        // ... and it does: the second subframe is complete for both
        send(12, second, 14..14)
        assertEquals(1L, store.inProgress(third))

        // Satellite 12 misses page 14 of the third subframe. Later pages without OSNMA data
        // aren't stored, but their time ends the third subframe once it's 10 s past its end
        send(12, third, 0..13)
        assertEquals(4L, store.started)
        val fourth = first.addSubframes(3)
        assertEquals(2L, store.inProgress(fourth.addSeconds(8)))
        assertEquals(0L, store.inProgress(fourth.addSeconds(PageStore.ENDED_ALLOWANCE_SECONDS)))
    }

    /**
     * Subframes end by the newest time two satellites have reached: one page placed too far ahead
     * (or one satellite alone) doesn't move it
     */
    @Test
    fun confirmedTimeNeedsTwoSatellites() {
        val t = Gst(1420, 3600)
        assertEquals(null, OsnmaEngine.confirmedTime(emptyList()))
        assertEquals(null, OsnmaEngine.confirmedTime(listOf(t, null)))
        assertEquals(t, OsnmaEngine.confirmedTime(listOf(t, t.addSeconds(2))))
        // Satellite 3's page was placed 5 subframes ahead: the time stays where the others are
        val misplaced = t.addSubframes(5)
        assertEquals(
            t.addSeconds(2),
            OsnmaEngine.confirmedTime(listOf(t, t.addSeconds(2), misplaced))
        )
    }
}
