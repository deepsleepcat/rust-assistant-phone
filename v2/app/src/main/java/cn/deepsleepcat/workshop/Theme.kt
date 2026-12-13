package cn.deepsleepcat.workshop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 素色浅色方案：白底深色字，primary 使用深蓝 #245E9D 并配白色 onPrimary 保证对比度。无渐变。 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF245E9D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E4F7),
    onPrimaryContainer = Color(0xFF001D33),
    secondary = Color(0xFF5B6B7A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE1E7EE),
    onSecondaryContainer = Color(0xFF181C20),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFF2F4F7),
    onSurfaceVariant = Color(0xFF5F6368),
    outline = Color(0xFF73777F),
    outlineVariant = Color(0xFFE2E4E8),
)

/** 素色深色方案：深灰底 #131416、白字，强调色 #ACCBFF。无渐变。 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFFACCBFF),
    onPrimary = Color(0xFF0E3057),
    primaryContainer = Color(0xFF304666),
    onPrimaryContainer = Color(0xFFD6E4F7),
    secondary = Color(0xFFBAC8DB),
    onSecondary = Color(0xFF253140),
    secondaryContainer = Color(0xFF3B4858),
    onSecondaryContainer = Color(0xFFD7E3F7),
    background = Color(0xFF131416),
    onBackground = Color(0xFFEEEEF3),
    surface = Color(0xFF131416),
    onSurface = Color(0xFFEEEEF3),
    surfaceVariant = Color(0xFF292A2E),
    onSurfaceVariant = Color(0xFFAFB1BC),
    outline = Color(0xFF8E9199),
    outlineVariant = Color(0xFF35373D),
)

/** 铁锈工坊 2.0 的 Material 3 主题，素色风格，跟随系统深浅色。 */
@Composable
fun WorkshopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
