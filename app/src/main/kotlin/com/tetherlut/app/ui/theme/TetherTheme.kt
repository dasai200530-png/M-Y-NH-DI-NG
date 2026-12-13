package com.tetherlut.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** Màu nhấn duy nhất của app: xanh dương sáng cho nút chính, icon đang chọn, thanh tiến độ. */
val Accent = Color(0xFF2D8CFF)

/** Màu nhấn ở chế độ ngoài nắng: sáng hơn một chút để nổi trên nền đen khi màn hình bị chói. */
val AccentSun = Color(0xFF5AA6FF)

/** Giao diện tối kiểu Lightroom / Capture One: nền đen, chữ trắng, ảnh là thứ nổi nhất. */
private val DarkColors: ColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0E3566),
    onPrimaryContainer = Color(0xFFD7E8FF),
    inversePrimary = Color(0xFF005DB8),
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E2733),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Accent,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF1E2733),
    onTertiaryContainer = Color(0xFFE6E6E6),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF0B0B0B),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFB0B0B0),
    surfaceTint = Accent,
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF121212),
    error = Color(0xFFFF6B6B),
    onError = Color.Black,
    errorContainer = Color(0xFF5A1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF5C5C5C),
    outlineVariant = Color(0xFF2A2A2A),
    scrim = Color.Black,
    surfaceBright = Color(0xFF2A2A2A),
    surfaceDim = Color(0xFF0B0B0B),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0F0F0F),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF222222),
)

/** Chế độ ngoài nắng: đen tuyền, chữ trắng tuyền, viền rõ. */
private val SunColors: ColorScheme = DarkColors.copy(
    primary = AccentSun,
    secondary = AccentSun,
    tertiary = AccentSun,
    surfaceTint = AccentSun,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFE8E8E8),
    secondaryContainer = Color(0xFF103A70),
    onSecondaryContainer = Color.White,
    outline = Color(0xFFBDBDBD),
    outlineVariant = Color(0xFF6E6E6E),
    surfaceDim = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1C1C1C),
    surfaceContainerHighest = Color(0xFF262626),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val NormalType = Typography()

/** Ngoài nắng: chữ đậm hơn để không bị "chìm" khi màn hình chói. */
private val SunType = Typography().let { t ->
    t.copy(
        bodySmall = t.bodySmall.copy(fontWeight = FontWeight.Medium),
        bodyMedium = t.bodyMedium.copy(fontWeight = FontWeight.Medium),
        bodyLarge = t.bodyLarge.copy(fontWeight = FontWeight.Medium),
        labelSmall = t.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
    )
}

/** Hệ số phóng to của chế độ ngoài nắng (kích thước icon/nút và cỡ chữ). */
object SunScale {
    const val SIZE = 1.12f
    const val FONT = 1.15f
}

@Composable
fun TetherTheme(sunlight: Boolean, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val density = if (sunlight) Density(base.density * SunScale.SIZE, base.fontScale * SunScale.FONT) else base
    CompositionLocalProvider(LocalDensity provides density) {
        MaterialTheme(
            colorScheme = if (sunlight) SunColors else DarkColors,
            shapes = AppShapes,
            typography = if (sunlight) SunType else NormalType,
            content = content,
        )
    }
}
