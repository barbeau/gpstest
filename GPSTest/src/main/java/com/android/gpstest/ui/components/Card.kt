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
package com.android.gpstest.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.MaterialTheme
import androidx.compose.material.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material's card, with a thin outline in the black theme: there, cards are as black as the
 * background, and neither a shadow nor a lighter color sets them apart. A card with a color of its
 * own needs none.
 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colors.surface,
    contentColor: Color = contentColorFor(backgroundColor),
    elevation: Dp = 1.dp,
    content: @Composable () -> Unit
) {
    androidx.compose.material.Card(
        modifier = modifier,
        backgroundColor = backgroundColor,
        contentColor = contentColor,
        border = if (backgroundColor == Color.Black) BorderStroke(1.dp, CARD_OUTLINE) else null,
        elevation = elevation,
        content = content
    )
}

private val CARD_OUTLINE = Color(0xFF333333)

/** Background of a dialog: dark gray in the black theme, so it stands out from the screen behind */
val dialogColor: Color
    @Composable get() {
        val surface = MaterialTheme.colors.surface
        return if (surface == Color.Black) Color(0xFF1E1E1E) else surface
    }
