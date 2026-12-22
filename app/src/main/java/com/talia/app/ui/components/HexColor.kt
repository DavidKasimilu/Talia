package com.talia.app.ui.components

import androidx.compose.ui.graphics.Color

fun parseHexColor(hex: String): Color {
    return try {
        val clean = hex.removePrefix("#")
        val colorLong = clean.toLong(16)
        if (clean.length == 6) {
            Color(colorLong or 0x00000000FF000000)
        } else {
            Color(colorLong)
        }
    } catch (_: Exception) {
        Color(0xFF4CAF50)
    }
}
