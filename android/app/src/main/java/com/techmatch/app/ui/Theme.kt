package com.techmatch.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun TechMatchTheme(darkMode: Boolean = false, content: @Composable () -> Unit) {
    val colors = if (darkMode) {
        darkColorScheme(
            primary = Color(0xFF91A8FF),
            onPrimary = Color(0xFF152040),
            secondary = Color(0xFF63CDBC),
            onSecondary = Color(0xFF102B2A),
            background = Color(0xFF101722),
            surface = Color(0xFF182231),
            onBackground = Color(0xFFE6EDF7),
            onSurface = Color(0xFFE6EDF7),
            error = Color(0xFFEF8B84),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF465FC7),
            onPrimary = Color.White,
            secondary = Color(0xFF2B9C8D),
            onSecondary = Color.White,
            background = Color(0xFFF4F6FB),
            surface = Color.White,
            error = Color(0xFFC05650),
        )
    }
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
