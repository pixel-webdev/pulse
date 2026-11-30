package com.pixelwebdev.pulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pixelwebdev.pulse.R
import com.pixelwebdev.pulse.domain.HeartRateZone

/**
 * PULSE visual system. Colors, type, and artwork references live here.
 *
 * Palette and type: this file. Licenses: third_party/orbitron, rajdhani, inter.
 * Live heart layers (tint these): res/drawable-nodpi/heart_body.png and heart_glow.png.
 *   The brand hero (res/drawable-nodpi/hero_heart.png, design/pulse/hero-heart.svg)
 *   stays magenta/cyan and is not the live heart.
 * Pulse: lub-dub is computed from RR intervals. The 60 BPM clip
 *   res/raw/heartbeat.mp4 is a reference only and is not played.
 * ECG unit path: res/raw/ecg_line.svg. Spec: design/pulse/live-pulse-spec.md.
 * Adaptive icon: res/drawable-nodpi/ic_launcher_foreground.png over
 *   ic_launcher_background.png. Full-bleed icons: design/pulse/icon-1024.png.
 * Notification icon: res/drawable/ic_stat_heart.xml stays a white silhouette.
 */
object PulsePalette {
    val void = Color(0xFF05070C)
    val panel = Color(0xFF0A1020)
    val panel2 = Color(0xFF121A2E)
    val grid = Color(0xFF1A2744)
    val magenta = Color(0xFFFF2D6A)
    val magentaDim = Color(0xFFB81E4A)
    val cyan = Color(0xFF00E8FF)
    val cyanDim = Color(0xFF0891B2)
    val violet = Color(0xFF8B5CFF)
    val highlight = Color(0xFFE0F7FF)
    val text = Color(0xFFE8EEF8)
    val textSecondary = Color(0xFF8B97B0)
    val textMuted = Color(0xFF556074)

    val zoneRest = Color(0xFF3D9BFF)
    val zoneFatBurn = Color(0xFF2EE6A6)
    val zoneCardio = Color(0xFFFFB020)
    val zonePeak = Color(0xFFFF2D6A)

    val background = void
    val surface = panel
    val surfaceHigh = panel2
    val stroke = grid
    val muted = textSecondary
    val neonPink = magenta
    val neonCyan = cyan
    val neonLime = zoneFatBurn
    val neonAmber = zoneCardio
}

fun HeartRateZone.color(): Color = when (this) {
    HeartRateZone.REST -> PulsePalette.zoneRest
    HeartRateZone.FAT_BURN -> PulsePalette.zoneFatBurn
    HeartRateZone.CARDIO -> PulsePalette.zoneCardio
    HeartRateZone.PEAK -> PulsePalette.zonePeak
}

object PulseArt {
    /** Brand mark. Not used for the live heart; it will not tint cleanly. */
    val hero: Int = R.drawable.hero_heart

    /** White rim and circuits. Tint with the zone color. */
    val heartBody: Int = R.drawable.heart_body

    /** White bloom, same registration as the body. Tint and fade per beat. */
    val heartGlow: Int = R.drawable.heart_glow

    /** Unit PQRST. The live strip time-maps this path. */
    val ecgLine: Int = R.raw.ecg_line

    /** Fixed 60 BPM reference. Never played as the live heart. */
    val pulseLoopRaw: Int = R.raw.heartbeat
}

val OrbitronFont = FontFamily(
    Font(R.font.orbitron_medium, FontWeight.Medium),
    Font(R.font.orbitron_bold, FontWeight.Bold),
)

val RajdhaniFont = FontFamily(
    Font(R.font.rajdhani_medium, FontWeight.Medium),
    Font(R.font.rajdhani_semibold, FontWeight.SemiBold),
    Font(R.font.rajdhani_bold, FontWeight.Bold),
)

val InterFont = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** Numerals. Kept so existing call sites stay on Orbitron. */
val DigitalFont = OrbitronFont

private val Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = OrbitronFont,
        fontWeight = FontWeight.Bold,
        fontSize = 84.sp,
        letterSpacing = (-1.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        letterSpacing = 0.5.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = 1.2.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 1.6.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 1.2.sp,
    ),
)

private val Colors = darkColorScheme(
    primary = PulsePalette.magenta,
    onPrimary = PulsePalette.void,
    secondary = PulsePalette.cyan,
    onSecondary = PulsePalette.void,
    tertiary = PulsePalette.violet,
    background = PulsePalette.void,
    onBackground = PulsePalette.text,
    surface = PulsePalette.panel,
    onSurface = PulsePalette.text,
    surfaceVariant = PulsePalette.panel2,
    onSurfaceVariant = PulsePalette.textSecondary,
    outline = PulsePalette.grid,
    error = PulsePalette.magenta,
)

@Composable
fun PulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Colors,
        typography = Typography,
        content = content,
    )
}
