package com.aether.gamespace.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object AetherColors {
    val CanvasWhite = Color(0xFFF4F6F9)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val SurfaceSoft = Color(0xFFF5F7FA)
    val BorderHairline = Color(0xFFDCE2EB)
    val BorderStrong = Color(0xFFC2CBD8)
    val InkPrimary = Color(0xFF0F141E)
    val InkSecondary = Color(0xFF525F75)
    val InkMuted = Color(0xFF8A95A8)
    val SignalOrange = Color(0xFFFF4D00)
    val PrecisionBlue = Color(0xFF0066FF)
    val EmeraldNominal = Color(0xFF059669)
    val CrimsonAlert = Color(0xFFDC2626)
}

private val LightColors = lightColorScheme(
    primary = AetherColors.SignalOrange,
    secondary = AetherColors.PrecisionBlue,
    background = AetherColors.CanvasWhite,
    surface = AetherColors.SurfaceWhite,
    onPrimary = Color.White,
    onBackground = AetherColors.InkPrimary,
    onSurface = AetherColors.InkPrimary
)

@Composable
fun AetherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
