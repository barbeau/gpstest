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
import com.android.gpstest.library.util.FormatUtils.formatTtff
import org.junit.Assert.assertEquals
import org.junit.Test

class TtffTest {
    @Test
    fun waitingUsesElapsedTimeEvenAfterDelayedRefresh() {
        val waiting = FirstFixState.Waiting(10_000L)
        assertEquals("0.0 sec", formatTtff(waiting, 10_000L))
        assertEquals("1.2 sec", formatTtff(waiting, 11_200L))
        assertEquals("7.9 sec", formatTtff(waiting, 17_876L))
    }

    @Test
    fun acquiredKeepsPlatformDurationAsTimeAdvances() {
        val acquired = FirstFixState.Acquired(2345)
        assertEquals("2.3 sec", formatTtff(acquired, 15_000L))
        assertEquals("2.3 sec", formatTtff(acquired, 90_000L))
        assertEquals("0.0 sec", formatTtff(FirstFixState.Acquired(0), 90_000L))
    }

    @Test
    fun idleAndResetClearTheFieldAndRestartUsesNewStartTime() {
        assertEquals("", formatTtff(FirstFixState.NotAcquired, 0L))
        assertEquals("3.0 sec", formatTtff(FirstFixState.Waiting(1000L), 4000L))
        assertEquals("", formatTtff(FirstFixState.NotAcquired, 5000L))
        assertEquals("0.0 sec", formatTtff(FirstFixState.Waiting(6000L), 6000L))
    }
}
