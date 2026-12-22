package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class RemoteStatusColors(
  val connected: Color,
  val warning: Color,
  val warningContainer: Color,
  val onWarningContainer: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
  RemoteStatusColors(
    connected = ConnectedGreenDark,
    warning = WarningAmberDark,
    warningContainer = WarningContainerDark,
    onWarningContainer = WarningAmberDark,
  )
}

private val DarkColorScheme =
  darkColorScheme(
    primary = LaserRedDark,
    onPrimary = Color(0xFF1A0605),
    primaryContainer = LaserContainerDark,
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = LinkBlueDark,
    onSecondary = Color(0xFF071A38),
    secondaryContainer = LinkContainerDark,
    onSecondaryContainer = Color(0xFFD6E4FF),
    background = ObsidianBg,
    onBackground = WarmIvory,
    surface = ObsidianSurface,
    onSurface = WarmIvory,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianCardHigh,
    surfaceContainerHighest = Color(0xFF30394D),
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF252D3D),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF471618),
    onErrorContainer = Color(0xFFFFD6D6),
  )

private val LightColorScheme =
  lightColorScheme(
    primary = LaserRedLight,
    onPrimary = Color.White,
    primaryContainer = LaserContainerLight,
    onPrimaryContainer = Color(0xFF410002),
    secondary = LinkBlueLight,
    onSecondary = Color.White,
    secondaryContainer = LinkContainerLight,
    onSecondaryContainer = Color(0xFF001C4D),
    background = PaperBg,
    onBackground = InkDark,
    surface = PaperSurface,
    onSurface = InkDark,
    surfaceVariant = PaperCardHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = PaperSurface,
    surfaceContainer = PaperCard,
    surfaceContainerHigh = PaperCardHigh,
    surfaceContainerHighest = Color(0xFFE2DED5),
    outline = PaperOutline,
    outlineVariant = Color(0xFFE3DED4),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
  )

private val RemoteShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun SlideRemoteTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val statusColors =
    if (darkTheme) {
      RemoteStatusColors(
        connected = ConnectedGreenDark,
        warning = WarningAmberDark,
        warningContainer = WarningContainerDark,
        onWarningContainer = Color(0xFFFDE68A),
      )
    } else {
      RemoteStatusColors(
        connected = ConnectedGreenLight,
        warning = WarningAmberLight,
        warningContainer = WarningContainerLight,
        onWarningContainer = Color(0xFF78350F),
      )
    }

  CompositionLocalProvider(LocalStatusColors provides statusColors) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = Typography,
      shapes = RemoteShapes,
      content = content,
    )
  }
}
