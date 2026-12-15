package es.altamirano.monteria.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import es.altamirano.common.ui.AppTheme
import es.altamirano.common.ui.withBrandSelection

// Verde de monte y naranja de chaleco, fijos (como en las demás apps, sin los colores del fondo de
// pantalla: con Material You lo seleccionado no se distinguía).
private val Monte = Color(0xFF3B5323)
private val MonteClaro = Color(0xFFA8CF8E)
private val Naranja = Color(0xFFE65100)

private val Claro = lightColorScheme(
    primary = Monte, onPrimary = Color.White, primaryContainer = Color(0xFFD5E8C4), onPrimaryContainer = Color(0xFF102000),
    secondary = Color(0xFF56624B), onSecondary = Color.White,
    tertiary = Naranja, onTertiary = Color.White, tertiaryContainer = Color(0xFFFFDBCB), onTertiaryContainer = Color(0xFF351000),
    background = Color(0xFFF8F6EE), onBackground = Color(0xFF1B1C17), surface = Color(0xFFF8F6EE), onSurface = Color(0xFF1B1C17),
    surfaceVariant = Color(0xFFE1E4D5), onSurfaceVariant = Color(0xFF44483D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F1E8), surfaceContainer = Color(0xFFECEBE2),
    surfaceContainerHigh = Color(0xFFE6E5DC), surfaceContainerHighest = Color(0xFFE1E0D7),
    outline = Color(0xFF75796C), outlineVariant = Color(0xFFC5C8BA),
).withBrandSelection(Monte, dark = false)

private val Oscuro = darkColorScheme(
    primary = MonteClaro, onPrimary = Color(0xFF1C3700), primaryContainer = Color(0xFF2B4F10), onPrimaryContainer = Color(0xFFD5E8C4),
    secondary = Color(0xFFBECBAE), onSecondary = Color(0xFF29341F),
    tertiary = Color(0xFFFFB693), onTertiary = Color(0xFF561F00), tertiaryContainer = Color(0xFF7A3000), onTertiaryContainer = Color(0xFFFFDBCB),
    background = Color(0xFF12140E), onBackground = Color(0xFFE3E3D9), surface = Color(0xFF12140E), onSurface = Color(0xFFE3E3D9),
    surfaceVariant = Color(0xFF44483D), onSurfaceVariant = Color(0xFFC5C8BA),
    surfaceContainerLowest = Color(0xFF0D0F09), surfaceContainerLow = Color(0xFF1B1C17), surfaceContainer = Color(0xFF1F201A),
    surfaceContainerHigh = Color(0xFF292B24), surfaceContainerHighest = Color(0xFF34362E),
    outline = Color(0xFF8F9285), outlineVariant = Color(0xFF44483D),
).withBrandSelection(MonteClaro, dark = true)

@Composable
fun MonteriaTheme(content: @Composable () -> Unit) = AppTheme(if (isSystemInDarkTheme()) Oscuro else Claro, content = content)
