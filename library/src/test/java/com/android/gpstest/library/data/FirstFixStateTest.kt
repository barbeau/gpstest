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
package com.android.gpstest.library.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstFixStateTest {

    @Test
    fun firstFix_countsFromNow() {
        assertEquals(
            FirstFixState.Acquired(2_000, 10_000),
            FirstFixState.NotAcquired.afterFix(2_000, 10_000)
        )
    }

    /** Update interval of 10 s or more: every fix is reported as a first fix */
    @Test
    fun laterFixes_keepTheTimeOfTheFirst() {
        val state = FirstFixState.NotAcquired
            .afterFix(20_000, 100_000)
            .afterFix(900, 115_000)
            .afterFix(1_200, 130_000)
        assertEquals(FirstFixState.Acquired(1_200, 100_000), state)
    }

    /** Joined a session of another app that already had its first fix: nothing else ends the wait */
    @Test
    fun locationWithoutFirstFix_endsTheWaitSinceRegistration() {
        val waiting = FirstFixState.Waiting(1_000, sinceRegistration = true)
        assertEquals(FirstFixState.Unavailable, waiting.afterLocation())
        assertEquals(FirstFixState.Unavailable, waiting.afterLocation().afterLocation())
        assertEquals(
            FirstFixState.Acquired(2_000, 3_000),
            waiting.afterLocation().afterFix(2_000, 3_000)
        )
    }

    @Test
    fun location_keepsTheWaitOfAReportedStart() {
        val waiting = FirstFixState.Waiting(1_000, sinceRegistration = true).afterStart(2_000)
        assertEquals(FirstFixState.Waiting(2_000), waiting)
        assertEquals(waiting, waiting.afterLocation())
        val acquired = waiting.afterFix(500, 2_500)
        assertEquals(acquired, acquired.afterLocation())
    }
}
