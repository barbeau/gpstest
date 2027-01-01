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
package com.android.gpstest.library.ui

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import com.android.gpstest.library.R

/**
 * [AppCompatImageView] for GNSS/SBAS flags in XML layouts (such as the Sky View legend) that rounds
 * the `24dp x 13dp` flag content dimensions first and adds view padding (e.g., the `1dp` border
 * frame) afterward, matching Compose's `Modifier.padding(1.dp).size(24.dp, 13.dp)` content pixel
 * dimensions across all standard and fractional screen densities.
 */
class FlagImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatImageView(context, attrs, defStyleAttr) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val contentWidth = resources.getDimensionPixelSize(R.dimen.flag_width)
        val contentHeight = resources.getDimensionPixelSize(R.dimen.flag_height)
        val desiredWidth = contentWidth + paddingLeft + paddingRight
        val desiredHeight = contentHeight + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }
}
