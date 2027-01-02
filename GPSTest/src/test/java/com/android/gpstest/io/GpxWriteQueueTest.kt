/*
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
package com.android.gpstest.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class GpxWriteQueueTest {

    private val written = ArrayList<Int>()
    private var full = false
    private val queue = GpxWriteQueue<Int> { batch ->
        if (full) throw IOException("No space left")
        written.addAll(batch)
    }

    @Test
    fun writesInOrder() {
        queue.add(listOf(1, 2))
        queue.add(listOf(3))
        assertEquals(3, queue.size)
        assertNull(queue.drain())
        assertEquals(listOf(1, 2, 3), written)
        assertEquals(0, queue.size)
    }

    @Test
    fun aFailedBatchStaysInFrontOfLaterOnes() {
        full = true
        queue.add(listOf(1, 2))
        assertNotNull(queue.drain())
        queue.add(listOf(3))
        assertNotNull(queue.drain())
        assertEquals(3, queue.size)

        full = false
        assertNull(queue.drain())
        assertEquals(listOf(1, 2, 3), written)
    }
}
