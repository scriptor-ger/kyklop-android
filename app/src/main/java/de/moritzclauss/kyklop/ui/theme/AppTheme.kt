// Central color and typography theme of the app.
// iOS counterpart: AppTheme in iOS (accent color).

package de.moritzclauss.kyklop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Colors for states (okay, warning, critical). Material 3 only knows `error`; green and orange extend it as
 * in iOS. The meaning is always conveyed by text and symbol as well.
 */
@Immutable
data class StatusColors(val okay: Color, val warning: Color, val critical: Color, val neutral: Color)

/** Status colors provided by [KyklopTheme]; the default is the light variant. */
val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(Color(0xFF2E7D32), Color(0xFFE65100), Color(0xFFBA1A1A), Color(0xFF757575))
}

/**
 * Fixed app colors derived from the iOS accent blue (see Color.kt), light and dark. Dynamic colors (Material
 * You) are intentionally off so the app carries its own blue, as in iOS.
 */
@Composable
fun KyklopTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val statusColors = if (darkTheme) {
        StatusColors(Color(0xFF81C784), Color(0xFFFFB74D), colorScheme.error, Color(0xFF9E9E9E))
    } else {
        StatusColors(Color(0xFF2E7D32), Color(0xFFE65100), colorScheme.error, Color(0xFF757575))
    }
    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
