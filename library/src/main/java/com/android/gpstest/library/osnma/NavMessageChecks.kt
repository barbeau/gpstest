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

/** What [NavMessageChecks] counted, for the "Known Android issues" screen */
data class NavMessageCounts(
    /** GPS L1 C/A, BeiDou D1 and GLONASS messages received */
    val messages: Long = 0,
    /** Of [messages], those that were the same as the satellite's previous one */
    val repeated: Long = 0,
    /** GPS and BeiDou messages marked as "parity passed" */
    val parityPassed: Long = 0,
    /** Of [parityPassed], those with words the phone didn't receive */
    val withFiller: Long = 0,
    /** GPS subframes 4 and 5 with a message ID */
    val gpsIdsChecked: Long = 0,
    /** Of [gpsIdsChecked], IDs that can't be the page number (1 to 25) */
    val gpsIdsWrong: Long = 0,
    /** GPS messages that show whether the words are as sent */
    val gpsFormatChecked: Long = 0,
    /** Of [gpsFormatChecked], those with words changed by the phone */
    val gpsFormatChanged: Long = 0
)

/**
 * Looks for bugs in how the phone delivers the messages of GPS, BeiDou and GLONASS. The Galileo
 * messages are checked where they're used, by the OSNMA code.
 *
 * Not thread safe: call it from a single thread.
 */
class NavMessageChecks {

    enum class Type { GPS, BEIDOU_D1, GLONASS }

    private class Delivery(
        val messageId: Int, val submessageId: Int, val data: ByteArray, val arrivalMillis: Long
    )

    private val previous = HashMap<Pair<Type, Int>, Delivery>()

    var counts = NavMessageCounts()
        private set

    /**
     * @param messageId as Android gives it, -1 if there's none
     * @param submessageId for GPS and BeiDou the number of the subframe, 1 to 5
     * @param parityPassed the phone says that all words were received without errors
     * @param arrivalMillis when the message arrived, on a clock that doesn't jump
     */
    fun add(
        type: Type,
        svid: Int,
        messageId: Int,
        submessageId: Int,
        parityPassed: Boolean,
        data: ByteArray,
        arrivalMillis: Long
    ) {
        // GPS and BeiDou messages contain their time, so none is sent twice. A GLONASS satellite
        // sends the same string again in the next frame, 30 s later, which can look like a repeat
        // if the strings in between are missing. So only a short time after the previous one
        val last = previous.put(
            type to svid, Delivery(messageId, submessageId, data.copyOf(), arrivalMillis)
        )
        val repeated = last != null && last.messageId == messageId &&
            last.submessageId == submessageId && last.data.contentEquals(data) &&
            arrivalMillis - last.arrivalMillis < REPEAT_MILLIS
        counts = counts.copy(
            messages = counts.messages + 1,
            repeated = counts.repeated + if (repeated) 1 else 0
        )
        if (type == Type.GLONASS || data.size < GpsWords.WORDS * 4) return
        val filler = hasFiller(data)
        if (parityPassed) {
            counts = counts.copy(
                parityPassed = counts.parityPassed + 1,
                withFiller = counts.withFiller + if (filler) 1 else 0
            )
        }
        if (type != Type.GPS || filler) return
        if (submessageId in 4..5 && messageId != -1) {
            counts = counts.copy(
                gpsIdsChecked = counts.gpsIdsChecked + 1,
                gpsIdsWrong = counts.gpsIdsWrong + if (messageId !in 1..GPS_PAGES) 1 else 0
            )
        }
        val asSent = GpsWords.parityOk(data, GpsWords.Format.AS_SENT)
        val changed = GpsWords.Format.entries.any {
            it != GpsWords.Format.AS_SENT && GpsWords.parityOk(data, it)
        }
        // Only messages that fit one of both show the difference: without a word that ends with
        // a 1, all formats look the same
        if (asSent != changed) {
            counts = counts.copy(
                gpsFormatChecked = counts.gpsFormatChecked + 1,
                gpsFormatChanged = counts.gpsFormatChanged + if (changed) 1 else 0
            )
        }
    }

    fun reset() {
        previous.clear()
        counts = NavMessageCounts()
    }

    companion object {
        private const val GPS_PAGES = 25

        /** Half a GLONASS frame */
        private const val REPEAT_MILLIS = 15_000L

        /** "Bad code", which the Pixel 8 Pro puts in place of words it didn't receive */
        private const val FILLER = 0x0BADC0DE

        /** Whether a word of a GPS or BeiDou message is a placeholder instead of received data */
        internal fun hasFiller(data: ByteArray): Boolean =
            (0 until GpsWords.WORDS).any { Bits.readInt(data, it * 32 + 2, 30) == FILLER }
    }
}
