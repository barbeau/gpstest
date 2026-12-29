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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Backgrounds of [StatusChip], by meaning. The same in the light and dark theme: the chip's white
 * text has a contrast of at least 4.5:1 on each (WCAG AA for small text).
 */
object ChipColors {
    /** Good: authenticated, working, not affected (5.1:1) */
    val Green = Color(0xFF2E7D32)

    /** Needs attention, or not known for sure (4.9:1) */
    val Amber = Color(0xFFA65F00)

    /** Better than expected: the phone delivers something Android doesn't declare (5.7:1) */
    val Blue = Color(0xFF1565C0)

    /** Failed, or a problem was found (5.0:1) */
    val Red = Color(0xFFD32F2F)

    /** No data, not checked (4.6:1) */
    val Gray = Color(0xFF757575)
}

/** A small rounded label with white bold text on [color] (one of [ChipColors]) */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/**
 * Places its children side by side, vertically centered, and continues on the next line when
 * the width runs out (like FlowRow, which this Compose version doesn't have)
 */
@Composable
fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val gapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        // Split into lines that fit the available width
        val lines = mutableListOf<MutableList<Placeable>>()
        var lineWidth = 0
        placeables.forEach { p ->
            val line = lines.lastOrNull()
            if (line == null || lineWidth + gapPx + p.width > constraints.maxWidth) {
                lines.add(mutableListOf(p))
                lineWidth = p.width
            } else {
                line.add(p)
                lineWidth += gapPx + p.width
            }
        }
        val lineHeights = lines.map { line -> line.maxOf { it.height } }
        val height = lineHeights.sum() + gapPx / 2 * (lines.size - 1).coerceAtLeast(0)
        val contentWidth = lines.maxOfOrNull { line ->
            line.sumOf { it.width } + gapPx * (line.size - 1)
        } ?: 0
        layout(
            contentWidth.coerceIn(constraints.minWidth, constraints.maxWidth),
            height.coerceIn(constraints.minHeight, constraints.maxHeight)
        ) {
            var y = 0
            lines.forEachIndexed { i, line ->
                var x = 0
                line.forEach { p ->
                    p.placeRelative(x, y + (lineHeights[i] - p.height) / 2)
                    x += p.width + gapPx
                }
                y += lineHeights[i] + gapPx / 2
            }
        }
    }
}
