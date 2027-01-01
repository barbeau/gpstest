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
package com.android.gpstest.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialCameraMoveTest {

    private val camera = InitialCameraMove()

    @Test
    fun movesAtTheFirstFixOnly() {
        camera.onGnssStarted()
        assertTrue(camera.onFix())
        assertFalse(camera.onFix())
    }

    @Test
    fun movesAgainAfterARestart() {
        camera.onGnssStarted()
        camera.onFix()
        camera.onGnssStarted()
        assertTrue(camera.onFix())
    }

    @Test
    fun staysWhereTheUserMovedIt() {
        camera.onGnssStarted()
        camera.onFix()
        camera.onMovedByUser()
        camera.onGnssStarted()
        assertFalse(camera.onFix())
    }

    @Test
    fun staysIfTheUserMovedItBeforeTheFirstFix() {
        camera.onGnssStarted()
        camera.onMovedByUser()
        assertFalse(camera.onFix())
    }

    /** A rotation creates the map and this class again, and GNSS counts as started again */
    @Test
    fun staysWhereTheUserMovedItAfterARotation() {
        camera.onGnssStarted()
        camera.onFix()
        camera.onMovedByUser()

        val moved = InitialCameraMove().apply { restore(camera.movedByUser) }
        moved.onGnssStarted()
        assertFalse(moved.onFix())

        val untouched = InitialCameraMove().apply { restore(InitialCameraMove().movedByUser) }
        untouched.onGnssStarted()
        assertTrue(untouched.onFix())
    }
}
