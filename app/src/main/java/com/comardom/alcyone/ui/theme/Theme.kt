package com.comardom.alcyone.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFF5A7CC),
    onPrimary = Color(0xFF402237),
    secondary = PurpleGrey80,
    tertiary = Pink80,
    background = Color(0xFF101820),
    onBackground = Color(0xFFF0F0F0),
    surface = Color(0xFF17212A),
    onSurface = Color(0xFFF0F0F0),
    surfaceVariant = Color(0xFF192732),
    onSurfaceVariant = Color(0xFFA5B1AD),
    surfaceContainerHigh = Color(0xFF2B3E4D),
    outline = Color(0xFF8799A6),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF3156A3),
    onPrimary = Color.White,
    secondary = PurpleGrey40,
    tertiary = Pink40,
    background = Color(0xFFF9F2EF),
    onBackground = Color(0xFF332B30),
    surface = Color(0xFFF5EBE8),
    onSurface = Color(0xFF332B30),
    surfaceVariant = Color(0xFFF1DEDE),
    onSurfaceVariant = Color(0xFF625661),
    surfaceContainerHigh = Color(0xFFE7D2D2),
    outline = Color(0xFF79666D),
)

@Composable
fun AlcyoneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
    ) {
        CompositionLocalProvider(LocalContentColor provides colorScheme.onSurface, content = content)
    }
}
