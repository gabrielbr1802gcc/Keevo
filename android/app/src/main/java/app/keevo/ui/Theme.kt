package app.keevo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val dark = darkColorScheme(primary = Color(0xFFB8B2FF), onPrimary = Color(0xFF241E56), secondary = Color(0xFF6ED7B5), background = Color(0xFF121117), surface = Color(0xFF1D1B23), surfaceVariant = Color(0xFF292631), onBackground = Color(0xFFF0EDF5), onSurface = Color(0xFFF0EDF5), onSurfaceVariant = Color(0xFFB5B0C1), outline = Color(0xFF484351), error = Color(0xFFFFB3B8))
private val light = lightColorScheme(primary = Color(0xFF6256BD), secondary = Color(0xFF168462), background = Color(0xFFF5F2FA), surface = Color.White, surfaceVariant = Color(0xFFEEE9F4))
@Composable fun KeevoTheme(theme: String, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (theme == "light" || (theme == "system" && !isSystemInDarkTheme())) light else dark,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)), content = content)
}
