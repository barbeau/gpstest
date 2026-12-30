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

/**
 * Decides when the map moves to the user's location by itself: at the first fix, and again at the
 * first fix after GNSS was restarted, as the user may be somewhere else by then. But never once the
 * user moved or zoomed the map by hand: then the position of the map is theirs.
 */
class InitialCameraMove {
    private var gotFix = false
    private var movedByUser = false

    /** GNSS started, or started again */
    fun onGnssStarted() {
        gotFix = false
    }

    /** The user moved, zoomed or rotated the map with a gesture */
    fun onMovedByUser() {
        movedByUser = true
    }

    /** @return true if the map should move to the location of this fix */
    fun onFix(): Boolean {
        val move = !gotFix && !movedByUser
        gotFix = true
        return move
    }
}
