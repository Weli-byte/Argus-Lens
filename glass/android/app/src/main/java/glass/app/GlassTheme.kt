package glass.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Cyan = Color(0xFF00D4FF)

private val GlassColors = darkColorScheme(
    primary = Cyan,
    onPrimary = Color(0xFF00151A),
    background = Color(0xFF080B0F),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF0D1117),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF9FB0C0),
    error = Color(0xFFFF5A5A),
)

@Composable
fun GlassTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = GlassColors, content = content)
}
