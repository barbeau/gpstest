/*
 * Copyright (C) 2026 GPSTest contributors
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
package com.android.gpstest.library.util

import com.android.gpstest.library.data.FirstFixState
import com.android.gpstest.library.util.FormatUtils.formatWaitingTime
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class TtffTest {
    @Test
    fun waitingTimeIsShownInTenths() {
        assertEquals("0.0s", formatWaitingTime(0L, Locale.US))
        assertEquals("1.2s", formatWaitingTime(1_200L, Locale.US))
        assertEquals("7.8s", formatWaitingTime(7_876L, Locale.US))
        assertEquals("0.0s", formatWaitingTime(-1L, Locale.US))
        assertEquals("1,2s", formatWaitingTime(1_200L, Locale.GERMANY))
    }

    @Test
    fun startBeginsWaitingAndStopEndsIt() {
        val waiting = FirstFixState.NotAcquired.afterStart(1_000L)
        assertEquals(FirstFixState.Waiting(1_000L), waiting)
        assertEquals(FirstFixState.NotAcquired, waiting.afterStop())
        assertEquals(FirstFixState.Waiting(6_000L), waiting.afterStart(6_000L))
    }

    @Test
    fun periodicRestartsKeepTheFirstFix() {
        val acquired = FirstFixState.Waiting(1_000L).afterFix(2_345, 3_345L)
        assertEquals(FirstFixState.Acquired(2_345, 3_345L), acquired)
        assertEquals(acquired, acquired.afterStop().afterStart(20_000L))
    }
}
