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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the checks on messages recorded on three phones ("Nav" lines of the CSV log) */
class NavMessageChecksTest {

    private fun counts(phone: String): NavMessageCounts {
        val checks = NavMessageChecks()
        javaClass.getResourceAsStream("/nav/${phone}_other.txt")!!.bufferedReader().forEachLine {
            val f = it.split(',')
            checks.add(
                type = when (f[2]) {
                    "257" -> NavMessageChecks.Type.GPS
                    "1281" -> NavMessageChecks.Type.BEIDOU_D1
                    else -> NavMessageChecks.Type.GLONASS
                },
                svid = f[1].toInt(),
                messageId = f[4].toInt(),
                submessageId = f[5].toInt(),
                parityPassed = f[3].toInt() and 1 != 0,
                data = ByteArray(f.size - 6) { i -> f[i + 6].trim().toByte() },
                // The arrival isn't in the log lines
                arrivalMillis = 0
            )
        }
        return checks.counts
    }

    private fun detected(phone: String): Set<KnownIssue> =
        KnownIssues.evaluate(KnownIssueChecks(other = counts(phone)))
            .filterValues { it.state == IssueState.DETECTED }.keys

    @Test
    fun eachPhoneHasItsOwnIssues() {
        assertEquals(
            setOf(KnownIssue.FILLER_WORDS, KnownIssue.GPS_WORDS_CHANGED), detected("pixel8pro")
        )
        assertEquals(setOf(KnownIssue.GPS_MESSAGE_IDS), detected("pixel10proxl"))
        assertEquals(
            setOf(KnownIssue.GPS_WORDS_CHANGED, KnownIssue.REPEATED_MESSAGES),
            detected("pixel11pro")
        )
    }

    /** With enough messages, what a phone doesn't have is ruled out */
    @Test
    fun othersAreRuledOut() {
        val pixel10 = KnownIssues.evaluate(KnownIssueChecks(other = counts("pixel10proxl")))
        assertEquals(IssueState.NOT_SEEN, pixel10.getValue(KnownIssue.GPS_WORDS_CHANGED).state)
        assertEquals(IssueState.NOT_SEEN, pixel10.getValue(KnownIssue.REPEATED_MESSAGES).state)
        val c = counts("pixel10proxl")
        assertTrue("$c", c.gpsFormatChecked >= 190 && c.gpsFormatChanged == 0L)
    }

    @Test
    fun reset_startsOver() {
        val checks = NavMessageChecks()
        repeat(2) { checks.addGlonass() }
        assertEquals(NavMessageCounts(messages = 2, repeated = 1), checks.counts)
        checks.reset()
        assertEquals(NavMessageCounts(), checks.counts)
        // The message before the reset is forgotten as well
        checks.addGlonass()
        assertEquals(NavMessageCounts(messages = 1), checks.counts)
    }

    /** A GLONASS string sent again in a later frame isn't a repeat, if those in between are missing */
    @Test
    fun glonassStringOfALaterFrame_isNoRepeat() {
        val checks = NavMessageChecks()
        checks.addGlonass(messageId = 1, arrivalMillis = 0)
        checks.addGlonass(messageId = 2, arrivalMillis = 1_000)
        checks.addGlonass(messageId = 2, arrivalMillis = 31_000)
        assertEquals(0L, checks.counts.repeated)
        checks.addGlonass(messageId = 2, arrivalMillis = 31_100)
        assertEquals(1L, checks.counts.repeated)
    }

    private fun NavMessageChecks.addGlonass(messageId: Int = 1, arrivalMillis: Long = 0) =
        add(NavMessageChecks.Type.GLONASS, 1, messageId, 1, true, ByteArray(11), arrivalMillis)
}
