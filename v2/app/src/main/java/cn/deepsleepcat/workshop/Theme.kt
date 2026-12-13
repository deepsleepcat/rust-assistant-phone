package cn.deepsleepcat.workshop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF001B3D),
    secondary = Color(0xFF2E7D5B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC4EED6),
    onSecondaryContainer = Color(0xFF002114),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9EC8FF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF8FD6B1),
    onSecondary = Color(0xFF003824),
    secondaryContainer = Color(0xFF0F5137),
    onSecondaryContainer = Color(0xFFC4EED6),
)

/** 铁锈工坊 2.0 的 Material 3 主题，蓝绿配色，支持深浅色跟随系统。 */
@Composable
fun WorkshopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
