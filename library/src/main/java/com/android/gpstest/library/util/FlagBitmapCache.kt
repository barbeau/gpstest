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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources

/**
 * Caches pre-rasterized GNSS/SBAS flag [Bitmap]s keyed by resource ID and target pixel dimensions.
 *
 * All flag drawables are `24dp x 13dp` vector drawables (`ic_flag_*.xml`). Rasterizing each active
 * constellation's vector drawable once at the exact physical pixel dimensions of the current
 * display density avoids per-row Compose `VectorPainter` sub-compositions, repeated XML vector
 * parsing, and 1 Hz `Resources.getValue` JNI lookups across dozens of satellite rows while keeping
 * crisp vector rendering across every screen density and display-size zoom level.
 */
object FlagBitmapCache {
    const val FLAG_WIDTH_DP = 24
    const val FLAG_HEIGHT_DP = 13

    private data class CacheKey(
        @param:DrawableRes val resId: Int,
        val widthPx: Int,
        val heightPx: Int,
    )

    // There are 8 distinct GNSS/SBAS flags; 24 entries comfortably hold multiple window densities
    private val cache = LruCache<CacheKey, Bitmap>(24)

    /**
     * Returns an immutable-semantics [Bitmap] rendered from the vector flag [resId] at
     * `[widthPx] x [heightPx]` physical pixels. Do not mutate the returned [Bitmap].
     */
    @JvmStatic
    fun getBitmap(
        context: Context,
        @DrawableRes resId: Int,
        widthPx: Int,
        heightPx: Int,
    ): Bitmap {
        val safeWidth = widthPx.coerceAtLeast(1)
        val safeHeight = heightPx.coerceAtLeast(1)
        val key = CacheKey(resId, safeWidth, safeHeight)
        cache.get(key)?.let { return it }

        val drawable = requireNotNull(AppCompatResources.getDrawable(context, resId)) {
            "Flag drawable resource not found: $resId"
        }.mutate()

        val bitmap = Bitmap.createBitmap(safeWidth, safeHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, safeWidth, safeHeight)
        drawable.draw(canvas)
        bitmap.prepareToDraw()

        synchronized(cache) {
            cache.get(key)?.let { return it }
            cache.put(key, bitmap)
        }
        return bitmap
    }
}
