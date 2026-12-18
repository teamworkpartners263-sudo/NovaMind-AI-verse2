package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NovaMindLightColorScheme = lightColorScheme(
    primary = IndigoPrimary,
    onPrimary = PureWhite,
    primaryContainer = IndigoContainer,
    onPrimaryContainer = IndigoOnContainer,
    secondary = IndigoPrimaryPressed,
    onSecondary = PureWhite,
    secondaryContainer = IndigoSoftSurface,
    onSecondaryContainer = IndigoPrimary,
    tertiary = IndigoAccent,
    onTertiary = PureWhite,
    background = CanvasTint,
    onBackground = InkPrimary,
    surface = PureWhite,
    onSurface = InkPrimary,
    surfaceVariant = IndigoSoftSurface,
    onSurfaceVariant = InkSecondary,
    outline = SurfaceBorder,
    outlineVariant = IndigoHairline,
    error = ErrorRed,
    onError = PureWhite,
    errorContainer = ErrorContainer,
    onErrorContainer = ErrorRed,
)

private val NovaMindShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun NovaMindTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = NovaMindLightColorScheme,
        typography = NovaMindTypography,
        shapes = NovaMindShapes,
        content = content,
    )
}
