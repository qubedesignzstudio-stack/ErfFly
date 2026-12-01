package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = SurveyTeal600,
    onPrimary = Color.White,
    primaryContainer = SurveyTeal100,
    onPrimaryContainer = ForestSlate900,
    secondary = BeaconAmber600,
    onSecondary = Color.White,
    secondaryContainer = BeaconAmber100,
    onSecondaryContainer = ForestSlate900,
    tertiary = ForestSlate700,
    onTertiary = Color.White,
    background = SurveyPaperLight,
    onBackground = SurveyInkLight,
    surface = SurveySurfaceLight,
    onSurface = SurveyInkLight,
    surfaceVariant = SurveySurfaceVariantLight,
    onSurfaceVariant = SurveyMutedLight,
    outline = SurveyOutlineLight,
    error = ErrorRed,
    onError = Color.White,
    errorContainer = ErrorRedLight,
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColorScheme = darkColorScheme(
    primary = SurveyTeal400,
    onPrimary = ForestSlate900,
    primaryContainer = SurveyTeal900,
    onPrimaryContainer = SurveyTeal100,
    secondary = BeaconAmber400,
    onSecondary = ForestSlate900,
    secondaryContainer = Color(0xFF452804),
    onSecondaryContainer = BeaconAmber100,
    tertiary = ForestSlate700,
    onTertiary = SurveyNightInk,
    background = SurveyNightBg,
    onBackground = SurveyNightInk,
    surface = SurveyNightSurface,
    onSurface = SurveyNightInk,
    surfaceVariant = SurveyNightSurfaceVariant,
    onSurfaceVariant = SurveyNightMuted,
    outline = SurveyNightOutline,
    error = ErrorRedDark,
    onError = ForestSlate900,
    errorContainer = Color(0xFF5C1515),
    onErrorContainer = ErrorRedLight,
)

private val ErfShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun ErfMapperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ErfMapperTypography,
        shapes = ErfShapes,
        content = content,
    )
}
