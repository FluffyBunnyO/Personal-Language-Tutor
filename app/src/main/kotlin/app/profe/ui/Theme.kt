package app.profe.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Terracotta = Color(0xFFE4572E)
val Saffron = Color(0xFFF3A712)
val Olive = Color(0xFF2E7D32)

private val Light = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF3B0A00),
    secondary = Saffron,
    onSecondary = Color(0xFF2B1700),
    secondaryContainer = Color(0xFFFFE8BF),
    onSecondaryContainer = Color(0xFF2B1700),
    tertiary = Olive,
    tertiaryContainer = Color(0xFFC8E6C9),
    background = Color(0xFFFFFBF7),
    surface = Color(0xFFFFFBF7),
    surfaceVariant = Color(0xFFF5E9E2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB59E),
    onPrimary = Color(0xFF5E1600),
    primaryContainer = Color(0xFF8A2A0B),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFFFFC85C),
    secondaryContainer = Color(0xFF5C4100),
    onSecondaryContainer = Color(0xFFFFE8BF),
    tertiary = Color(0xFF9CD69F),
    tertiaryContainer = Color(0xFF1B5E20),
)

@Composable
fun ProfeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
