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

/**
 * Batches waiting to be written to one file, oldest first. A batch leaves the queue only after it
 * was written, so a failed write loses nothing, and a later batch can't overtake it.
 *
 * [add] can be called from any thread, [drain] only from the one thread that writes.
 */
class GpxWriteQueue<T>(private val write: (List<T>) -> Unit) {

    private val batches = ArrayDeque<List<T>>()

    /** Number of items (not batches) not written yet */
    val size: Int
        @Synchronized get() = batches.sumOf { it.size }

    @Synchronized
    fun add(batch: List<T>) {
        if (batch.isNotEmpty()) batches.addLast(batch)
    }

    /**
     * Writes everything that's waiting, and stops at the first failure.
     * @return the failure, or null if everything was written
     */
    fun drain(): Exception? {
        while (true) {
            val next = synchronized(this) { batches.firstOrNull() } ?: return null
            try {
                write(next)
            } catch (e: Exception) {
                return e
            }
            synchronized(this) { batches.removeFirst() }
        }
    }
}
