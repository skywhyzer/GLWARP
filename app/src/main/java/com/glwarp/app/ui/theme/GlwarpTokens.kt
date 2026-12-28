package com.glwarp.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Shared spacing, radii, list-row and chip metrics so every screen uses one calm visual grid.
 */
object GlwarpTokens {
    val ScreenPadding = 16.dp
    val CardPadding = 16.dp
    val SectionSpacing = 14.dp

    val CardRadius = 22.dp
    val InnerRadius = 16.dp
    val ButtonRadius = 14.dp
    val ChipRadius = 10.dp
    val ChipHeight = 28.dp
    val ChipHorizontalPadding = 10.dp

    val ListRowHorizontalPadding = 16.dp
    val ListRowVerticalPadding = 13.dp
    val DividerStartIndent = 56.dp
}

val GlwarpShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(GlwarpTokens.ChipRadius),
    medium = RoundedCornerShape(GlwarpTokens.InnerRadius),
    large = RoundedCornerShape(GlwarpTokens.CardRadius),
    extraLarge = RoundedCornerShape(28.dp)
)
