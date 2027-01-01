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
package com.android.gpstest.library.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatDurationTest {

    @Test
    fun seconds() {
        assertEquals("0s", FormatUtils.formatDuration(0))
        assertEquals("0s", FormatUtils.formatDuration(999))
        assertEquals("45s", FormatUtils.formatDuration(45_000))
        assertEquals("59s", FormatUtils.formatDuration(59_999))
    }

    @Test
    fun minutes() {
        assertEquals("1m 0s", FormatUtils.formatDuration(60_000))
        assertEquals("13m 45s", FormatUtils.formatDuration(825_000))
        assertEquals("59m 59s", FormatUtils.formatDuration(3_599_000))
    }

    @Test
    fun hours() {
        assertEquals("1h 0m 0s", FormatUtils.formatDuration(3_600_000))
        assertEquals("1h 2m 3s", FormatUtils.formatDuration(3_723_000))
        assertEquals("26h 0m 5s", FormatUtils.formatDuration(93_605_000))
    }

    @Test
    fun negativeIsZero() {
        assertEquals("0s", FormatUtils.formatDuration(-5_000))
    }

    /** A hot start can take less than a second; it has a fix, so it isn't empty */
    @Test
    fun ttff() {
        assertEquals("0s", FormatUtils.formatTtff(0))
        assertEquals("0s", FormatUtils.formatTtff(999))
        assertEquals("0s", FormatUtils.formatTtff(-5_000))
        assertEquals("38s", FormatUtils.formatTtff(38_400))
    }
}
