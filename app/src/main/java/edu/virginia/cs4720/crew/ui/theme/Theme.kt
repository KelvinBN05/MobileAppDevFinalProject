package edu.virginia.cs4720.crew.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Green10 = Color(0xFF00201A)
private val Green40 = Color(0xFF1F6F5C)
private val Green80 = Color(0xFF8DD5BE)
private val Green90 = Color(0xFFA9F2D9)
private val Slate40 = Color(0xFF4B635B)
private val Slate80 = Color(0xFFB2CCC2)
private val Amber40 = Color(0xFF8A5100)
private val Amber80 = Color(0xFFFFB870)

private val LightColors = lightColorScheme(
    primary = Green40,
    onPrimary = Color.White,
    primaryContainer = Green90,
    onPrimaryContainer = Green10,
    secondary = Slate40,
    tertiary = Amber40,
)

private val DarkColors = darkColorScheme(
    primary = Green80,
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF005142),
    onPrimaryContainer = Green90,
    secondary = Slate80,
    tertiary = Amber80,
)

/** N4: Material 3 theme with light and dark mode. Brand colors (no dynamic color) for a consistent look. */
@Composable
fun CrewTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}
