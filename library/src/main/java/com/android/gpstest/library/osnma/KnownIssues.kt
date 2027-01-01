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

/** Where a [KnownIssue] is reported */
enum class IssueTracker(private val baseUrl: String) {
    /** Android's public issue tracker */
    GOOGLE("https://issuetracker.google.com/issues/"),

    /** GPSTest's own issues, for bugs that aren't reported to Google (yet) */
    GPSTEST("https://github.com/barbeau/gpstest/issues/");

    fun url(number: Long): String = baseUrl + number
}

/**
 * Bugs in how Android delivers navigation messages, found while adding OSNMA (Galileo) and in
 * logs of the same phones (GPS, BeiDou and GLONASS).
 * GPSTest works around the Galileo ones, and doesn't decode the other messages; the "Known Android issues" screen shows which ones this phone
 * and its software version have, as detected in the data it delivers (not from a list of
 * devices, which would go stale with every system update).
 *
 * @param issueNumber the number of the issue in [tracker]
 * @param tracker where the issue is reported
 * @param dependsOnReception true if poor reception looks the same as the issue. Then it's the
 * other way round than for the others: seeing it proves nothing, but data that doesn't show it
 * proves that this Android build works (see [KnownIssuesHistory.record])
 */
enum class KnownIssue(
    val issueNumber: Long,
    val tracker: IssueTracker = IssueTracker.GOOGLE,
    val dependsOnReception: Boolean = false
) {
    /** TYPE_GAL_I pages shifted by 4 bits (seen on the Pixel 8 Pro) */
    SHIFTED_LAYOUT(580675649),

    /**
     * TYPE_GAL_I pages with bytes moved and overwritten, so 14 bits are lost; GPSTest recovers
     * them from the CRC ([InavLayout.REPACKED_CRC_RECOVERED], seen on the POCO M4 Pro 5G with
     * MediaTek Dimensity 810). Not reported to Google yet
     */
    REPACKED_LAYOUT(910, IssueTracker.GPSTEST),

    /** Fewer than half of the subframes complete although the satellites are tracked (Pixel 8 Pro) */
    MISSING_PAGES(580885286, dependsOnReception = true),

    /** Pages delivered twice in a row (Pixel 11 Pro) */
    REPEATED_PAGES(583449761),

    /** The last page of a subframe carries the next subframe's number (Pixel 11 Pro) */
    LAST_PAGE_NEXT_SUBFRAME(583431466),

    /** Message IDs that aren't subframe numbers (Pixel 10 Pro XL) */
    MESSAGE_IDS_NOT_SUBFRAMES(583449762),

    /**
     * GPS and BeiDou messages with 0x0BADC0DE in place of words that weren't received, although
     * they're marked as "parity passed" (Pixel 8 Pro)
     */
    FILLER_WORDS(601265741),

    /** GPS words not as sent, but with bits turned over (Pixel 8 Pro and 11 Pro) */
    GPS_WORDS_CHANGED(601492757),

    /** Message IDs of GPS subframes 4 and 5 above 25, the last page (Pixel 10 Pro XL) */
    GPS_MESSAGE_IDS(601492758),

    /** GPS, BeiDou and GLONASS messages delivered twice, as [REPEATED_PAGES] (Pixel 11 Pro) */
    REPEATED_MESSAGES(583449761);

    /** Whether it's about Galileo messages; the others are about GPS, BeiDou and GLONASS */
    val galileo: Boolean
        get() = this != FILLER_WORDS && this != GPS_WORDS_CHANGED && this != GPS_MESSAGE_IDS &&
            this != REPEATED_MESSAGES

    /** Link to the issue in its tracker */
    val url: String get() = tracker.url(issueNumber)
}

/** Whether an issue showed up */
enum class IssueState {
    /** Seen in the data */
    DETECTED,

    /** Checked with enough data, and not seen */
    NOT_SEEN,

    /** Seen on an earlier Android build of this phone, not (yet) on the current one */
    SEEN_BEFORE_UPDATE,

    /** Not enough data yet (e.g. no Galileo pages, or no message IDs to compare) */
    NOT_CHECKED
}

/**
 * What the current session found out about the issues: the counts the OSNMA code keeps anyway.
 *
 * @param pages Galileo I/NAV pages received
 * @param layout the detected layout of the pages, or null while not known yet
 * @param pagesRepeated pages dropped because they repeated the satellite's previous one
 * @param subframeNumbersChecked message IDs compared with the exact time of their page
 * @param subframeNumbersWrong of those, IDs that weren't the subframe at all
 * @param lastPagesChecked last pages of a subframe placed by their subframe number
 * @param subframeNumbersNext of those, the ones that carried the next subframe's number
 * @param subframesStarted OSNMA subframes that started while satellites were tracked and have
 *   ended (the newest subframe's incomplete ones may still be completed, so they aren't counted)
 * @param subframesComplete of those, the ones received completely
 * @param other what was counted in the messages of GPS, BeiDou and GLONASS
 */
data class KnownIssueChecks(
    val pages: Long = 0,
    val layout: InavLayout? = null,
    val pagesRepeated: Long = 0,
    val subframeNumbersChecked: Int = 0,
    val subframeNumbersWrong: Int = 0,
    val lastPagesChecked: Int = 0,
    val subframeNumbersNext: Int = 0,
    val subframesStarted: Long = 0,
    val subframesComplete: Long = 0,
    val other: NavMessageCounts = NavMessageCounts()
)

/**
 * The result for one issue in this session.
 *
 * @param checked how much data the result is based on, e.g. pages or subframe numbers; 0 if
 * there's nothing to compare yet
 * @param found how often the issue showed up in that data
 */
data class IssueResult(
    val state: IssueState,
    val checked: Long = 0,
    val found: Long = 0,
    /**
     * Set with [IssueState.NOT_CHECKED] when the check can't work on this phone at all, rather
     * than waiting for more data: the last-page check needs message IDs that are subframe
     * numbers (see [KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES])
     */
    val notPossible: Boolean = false
)

/** Decides from [KnownIssueChecks] whether each issue showed up */
object KnownIssues {

    /** Pages needed before repeats can be ruled out */
    const val MIN_PAGES_FOR_REPEATS = 300L

    /** Repeats needed to count as the issue (a single one could be a coincidence) */
    const val MIN_REPEATS = 3L

    /** Message IDs needed before their meaning can be judged */
    const val MIN_SUBFRAME_NUMBERS = 10

    /** Next-subframe numbers needed to count as the issue */
    const val MIN_NEXT_NUMBERS = 3

    /** Last pages of a subframe needed before the issue can be ruled out */
    const val MIN_LAST_PAGES = 10

    /** Subframes needed before the share of complete ones means something */
    const val MIN_SUBFRAMES = 10L

    /** Fewer complete subframes than this share count as many pages missing */
    const val MIN_COMPLETE_SHARE = 0.5

    /** GPS and BeiDou messages needed before filled words can be ruled out */
    const val MIN_MESSAGES_FOR_FILLER = 300L

    /** Messages needed to judge the IDs or the words of GPS messages */
    const val MIN_GPS_MESSAGES = 10L

    /**
     * The result of every issue for this session. Results that are the same as in [previous] are
     * the same objects, so the screen can skip the cards that didn't change.
     */
    fun evaluate(
        c: KnownIssueChecks,
        previous: Map<KnownIssue, IssueResult> = emptyMap()
    ): Map<KnownIssue, IssueResult> = KnownIssue.entries.associateWith { issue ->
        val result = evaluate(issue, c)
        previous[issue]?.takeIf { it == result } ?: result
    }

    fun evaluate(issue: KnownIssue, c: KnownIssueChecks): IssueResult = when (issue) {
        KnownIssue.SHIFTED_LAYOUT -> layoutResult(c, InavLayout.SHIFTED_4)

        KnownIssue.REPACKED_LAYOUT -> layoutResult(c, InavLayout.REPACKED_CRC_RECOVERED)

        KnownIssue.REPEATED_PAGES -> when {
            c.pagesRepeated >= MIN_REPEATS ->
                IssueResult(IssueState.DETECTED, c.pages, c.pagesRepeated)
            // Fewer repeats than needed: not seen, but the count is kept so the screen doesn't
            // claim there were none
            c.pages >= MIN_PAGES_FOR_REPEATS ->
                IssueResult(IssueState.NOT_SEEN, c.pages, c.pagesRepeated)
            else -> IssueResult(IssueState.NOT_CHECKED, c.pages)
        }

        // Only meaningful if the IDs are subframe numbers at all
        KnownIssue.LAST_PAGE_NEXT_SUBFRAME -> when {
            idsAreNotSubframes(c) && c.subframeNumbersChecked >= MIN_SUBFRAME_NUMBERS ->
                IssueResult(IssueState.NOT_CHECKED, c.lastPagesChecked.toLong(), notPossible = true)
            c.subframeNumbersNext >= MIN_NEXT_NUMBERS -> IssueResult(
                IssueState.DETECTED,
                c.lastPagesChecked.toLong(),
                c.subframeNumbersNext.toLong()
            )
            c.lastPagesChecked >= MIN_LAST_PAGES ->
                IssueResult(IssueState.NOT_SEEN, c.lastPagesChecked.toLong())
            else -> IssueResult(IssueState.NOT_CHECKED, c.lastPagesChecked.toLong())
        }

        KnownIssue.MESSAGE_IDS_NOT_SUBFRAMES -> when {
            c.subframeNumbersChecked < MIN_SUBFRAME_NUMBERS ->
                IssueResult(IssueState.NOT_CHECKED, c.subframeNumbersChecked.toLong())
            idsAreNotSubframes(c) -> IssueResult(
                IssueState.DETECTED,
                c.subframeNumbersChecked.toLong(),
                c.subframeNumbersWrong.toLong()
            )
            else -> IssueResult(IssueState.NOT_SEEN, c.subframeNumbersChecked.toLong())
        }

        KnownIssue.FILLER_WORDS -> counted(
            c.other.parityPassed, c.other.withFiller, MIN_MESSAGES_FOR_FILLER
        )

        KnownIssue.GPS_WORDS_CHANGED -> counted(
            c.other.gpsFormatChecked, c.other.gpsFormatChanged, MIN_GPS_MESSAGES
        )

        KnownIssue.GPS_MESSAGE_IDS -> counted(
            c.other.gpsIdsChecked, c.other.gpsIdsWrong, MIN_GPS_MESSAGES
        )

        KnownIssue.REPEATED_MESSAGES -> counted(
            c.other.messages, c.other.repeated, MIN_PAGES_FOR_REPEATS
        )

        // Poor reception looks the same, so the screen says "likely"
        KnownIssue.MISSING_PAGES -> when {
            c.subframesStarted < MIN_SUBFRAMES ->
                IssueResult(IssueState.NOT_CHECKED, c.subframesStarted)
            c.subframesComplete < c.subframesStarted * MIN_COMPLETE_SHARE ->
                IssueResult(IssueState.DETECTED, c.subframesStarted, c.subframesComplete)
            else -> IssueResult(IssueState.NOT_SEEN, c.subframesStarted, c.subframesComplete)
        }
    }

    /**
     * The result of an issue that is found by counting: seen from [MIN_REPEATS] cases on, ruled
     * out after [enough] messages with fewer
     */
    private fun counted(checked: Long, found: Long, enough: Long) = IssueResult(
        state = when {
            found >= MIN_REPEATS -> IssueState.DETECTED
            checked >= enough -> IssueState.NOT_SEEN
            else -> IssueState.NOT_CHECKED
        },
        checked = checked,
        found = found
    )

    /**
     * The result of an issue that is a page layout ([issueLayout]): known as soon as the layout
     * was detected from the CRC of the pages. A phone has only one layout, so any other one rules
     * the issue out. No pages in this session: the layout may be kept from before tracking
     * stopped, but it's no result of this session (the screen then shows the earlier sessions'
     * result).
     */
    private fun layoutResult(c: KnownIssueChecks, issueLayout: InavLayout): IssueResult = when {
        c.layout == null || c.pages == 0L -> IssueResult(IssueState.NOT_CHECKED)
        c.layout == issueLayout -> IssueResult(IssueState.DETECTED, c.pages, c.pages)
        else -> IssueResult(IssueState.NOT_SEEN, c.pages)
    }

    /**
     * Same rule as the time tracker uses to ignore the IDs (InavTimeTracker.subframeNumbersTrusted):
     * more than 1 wrong per 10 that match. The matching ones are the checked minus the wrong ones,
     * so 10 matching and 1 wrong is still fine, 9 matching and 1 wrong is not.
     */
    private fun idsAreNotSubframes(c: KnownIssueChecks) =
        c.subframeNumbersWrong * 10 > c.subframeNumbersChecked - c.subframeNumbersWrong
}

/**
 * What was found out in earlier sessions, kept per Android build: a system update may fix an
 * issue (or bring one), so results of another build only count as "seen before the update".
 *
 * @param build the build the sets belong to (Build.FINGERPRINT)
 * @param buildSinceMillis when this build was first seen (wall clock), for "checked since"
 * @param detected issues seen on this build
 * @param notSeen issues checked on this build with enough data, and not seen
 * @param detectedBefore issues seen on earlier builds of this phone
 */
data class KnownIssuesHistory(
    val build: String = "",
    val buildSinceMillis: Long = 0,
    val detected: Set<KnownIssue> = emptySet(),
    val notSeen: Set<KnownIssue> = emptySet(),
    val detectedBefore: Set<KnownIssue> = emptySet()
) {
    /** The history for [currentBuild]: after an update, what was seen moves to [detectedBefore] */
    fun forBuild(currentBuild: String, nowMillis: Long): KnownIssuesHistory =
        if (currentBuild == build) this else KnownIssuesHistory(
            build = currentBuild,
            buildSinceMillis = nowMillis,
            detectedBefore = detectedBefore + detected
        )

    /**
     * Adds this session's results. An issue seen once on this build stays detected, except one
     * that poor reception can look like ([KnownIssue.dependsOnReception]): once a session on this
     * build ruled it out, it stays ruled out, e.g. after a first start indoors.
     */
    fun record(results: Map<KnownIssue, IssueResult>): KnownIssuesHistory {
        val anyDetected = detected + results.filterValues { it.state == IssueState.DETECTED }.keys
        val anyNotSeen = notSeen + results.filterValues { it.state == IssueState.NOT_SEEN }.keys
        val both = anyDetected intersect anyNotSeen
        val (ruledOut, confirmed) = both.partition { it.dependsOnReception }
        return copy(detected = anyDetected - ruledOut, notSeen = anyNotSeen - confirmed)
    }

    /**
     * What the screen shows for [issue]: this session's result where it found the issue or ruled
     * it out, otherwise what earlier sessions found. Which one wins if they differ is the same as
     * in [record].
     */
    fun stateOf(issue: KnownIssue, session: IssueResult?): IssueState {
        val seen = session?.state == IssueState.DETECTED || issue in detected
        val ruledOut = session?.state == IssueState.NOT_SEEN || issue in notSeen
        return when {
            seen && ruledOut ->
                if (issue.dependsOnReception) IssueState.NOT_SEEN else IssueState.DETECTED
            seen -> IssueState.DETECTED
            ruledOut -> IssueState.NOT_SEEN
            issue in detectedBefore -> IssueState.SEEN_BEFORE_UPDATE
            else -> IssueState.NOT_CHECKED
        }
    }
}
