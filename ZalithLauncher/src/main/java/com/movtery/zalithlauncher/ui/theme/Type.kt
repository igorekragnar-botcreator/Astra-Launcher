/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.unit.sp
import com.movtery.zalithlauncher.R

/** Bundled OFL Cyrillic families. Names retained for source compatibility. */
@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resource: Int) = FontFamily(
    *listOf(400,500,600,700).map { weight ->
        Font(resource, FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }.toTypedArray()
)
val SoraDisplay = variableFamily(R.font.tektur_variable)
val GeistSans = variableFamily(R.font.onest_variable)

val GeistMono = FontFamily(
    Font(R.font.geist_mono_regular, FontWeight.Normal),
    Font(R.font.geist_mono_medium, FontWeight.Medium),
    Font(R.font.geist_mono_semibold, FontWeight.SemiBold),
)

private fun sora(
    fontSize: Int,
    lineHeight: Int,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: Double = 0.0
) = TextStyle(
    fontFamily = SoraDisplay,
    fontWeight = weight,
    fontSize = fontSize.sp,
    lineHeight = lineHeight.sp,
    fontFeatureSettings = "tnum",
    letterSpacing = letterSpacing.sp
)

private fun geist(
    fontSize: Int,
    lineHeight: Int,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: Double = 0.0
) = TextStyle(
    fontFamily = GeistSans,
    fontWeight = weight,
    fontSize = fontSize.sp,
    lineHeight = lineHeight.sp,
    fontFeatureSettings = "tnum",
    letterSpacing = letterSpacing.sp
)

val AppTypography = Typography(
    displayLarge = sora(40, 42, FontWeight.SemiBold, -0.6),
    displayMedium = sora(45, 52, FontWeight.SemiBold, -0.4),
    displaySmall = sora(36, 38, FontWeight.SemiBold, -0.5),
    headlineLarge = sora(32, 40, FontWeight.SemiBold, -0.25),
    headlineMedium = sora(28, 36, FontWeight.SemiBold, -0.2),
    headlineSmall = sora(28, 30, FontWeight.SemiBold, -0.3),
    titleLarge = sora(22, 26, FontWeight.SemiBold, -0.2),
    titleMedium = sora(16, 20, FontWeight.SemiBold, 0.0),
    titleSmall = sora(14, 20, FontWeight.Medium, 0.1),
    bodyLarge = geist(15, 20, FontWeight.SemiBold, 0.0),
    bodyMedium = geist(14, 20, FontWeight.Medium, 0.0),
    bodySmall = geist(13, 18, FontWeight.Medium, 0.0),
    labelLarge = geist(14, 20, FontWeight.Medium, 0.1),
    labelMedium = geist(12, 16, FontWeight.Medium, 0.5),
    labelSmall = geist(12, 16, FontWeight.Medium, 0.5)
)
