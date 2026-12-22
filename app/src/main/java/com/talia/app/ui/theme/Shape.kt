package com.talia.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Shape scale. Use these through `MaterialTheme.shapes.*` instead of
 * `RoundedCornerShape(24.dp)`.
 *
 *  extraSmall  8dp  – chips, small badges, tooltips
 *  small      12dp  – inner buttons, text fields, action rows
 *  medium     16dp  – cards, list rows, menus
 *  large      24dp  – bottom sheets, large cards, FABs
 *  extraLarge 28dp  – dialogs, search bar, big pills
 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
