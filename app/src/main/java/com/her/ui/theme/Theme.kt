package com.her.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.her.R
import com.her.domain.Feeling
import com.her.ui.orbs.ProvideOrbClock

private val Night = Color(0xFF140E0B)
private val NightSurface = Color(0xFF1E1611)
private val NightSurfaceHigh = Color(0xFF2A1F18)
private val NightInk = Color(0xFFF4EDE4)
private val NightMute = Color(0xFFB9A99A)
private val NightGlow = Color(0xFFFF9670)

private val Dawn = Color(0xFFF6EBDF)
private val DawnSurface = Color(0xFFFFF9F3)
private val DawnSurfaceHigh = Color(0xFFF2E6D8)
private val DawnInk = Color(0xFF2A1E17)
private val DawnMute = Color(0xFF6F6054)
private val Terracotta = Color(0xFFA64F28)

/** The warm-glow extras Material's scheme has no slot for. */
@Immutable
data class HerColors(
    val glowCoral: Color,
    val glowAmber: Color,
    val glowRose: Color,
    val halo: Color,
    val glassFill: Color,
    val glassStroke: Color,
    val grainAlpha: Float,
    val ambientAlpha: Float,
    val orbInkFar: Color,
    val orbInkNear: Color,
    val palettes: List<List<Color>>,
    val feelingPalettes: Map<Feeling, List<Color>>,
) {
    val glow: List<Color> get() = listOf(glowCoral, glowAmber, glowRose)
}

private val NightHer = HerColors(
    glowCoral = Color(0xFFFF8A65),
    glowAmber = Color(0xFFF6B26B),
    glowRose = Color(0xFFE57A8A),
    halo = Color(0xFFFF9E6E),
    glassFill = Color(0xFF2B1F1A),
    glassStroke = Color(0x1FFFD2AE),
    grainAlpha = 0.025f,
    ambientAlpha = 0.07f,
    orbInkFar = Color(0xFF5A3F31),
    orbInkNear = Color(0xFFFFE9D2),
    palettes = listOf(
        listOf(Color(0xFFFF8A65), Color(0xFFF6B26B), Color(0xFFE57A8A)),
        listOf(Color(0xFFFFB088), Color(0xFFFFC9A0), Color(0xFFE89A7A)),
        listOf(Color(0xFFF0C46A), Color(0xFFE8A84A), Color(0xFFD4894A)),
        listOf(Color(0xFFD4786A), Color(0xFFC45A68), Color(0xFFA84858)),
        listOf(Color(0xFFFF8A50), Color(0xFFFFB060), Color(0xFFE06070)),
    ),
    feelingPalettes = mapOf(
        Feeling.CALM to listOf(Color(0xFFFFB088), Color(0xFFFFC9A0), Color(0xFFE89A7A)),
        Feeling.CURIOUS to listOf(Color(0xFFF0C46A), Color(0xFFE8A84A), Color(0xFFD4894A)),
        Feeling.PLAYFUL to listOf(Color(0xFFFF8A50), Color(0xFFFFB060), Color(0xFFE06070)),
        Feeling.TENDER to listOf(Color(0xFFE57A8A), Color(0xFFF2A0B0), Color(0xFFC45A78)),
        Feeling.GLAD to listOf(Color(0xFFFFD27A), Color(0xFFF6B26B), Color(0xFFFF9E6E)),
        Feeling.CONCERNED to listOf(Color(0xFFA88AC8), Color(0xFF8A7AB8), Color(0xFFC48AA8)),
        Feeling.WISTFUL to listOf(Color(0xFF8AA4C8), Color(0xFFA89AC0), Color(0xFFC49AAA)),
        Feeling.HOPEFUL to listOf(Color(0xFFE8C87A), Color(0xFFC8D48A), Color(0xFFF0B070)),
        Feeling.PENSIVE to listOf(Color(0xFF9AA8C0), Color(0xFFB8A8C8), Color(0xFF8A9AB0)),
        Feeling.RELIEVED to listOf(Color(0xFFA8D4B8), Color(0xFFD4E8C8), Color(0xFFF0D4A8)),
    ),
)

private val DawnHer = HerColors(
    glowCoral = Color(0xFFE2724A),
    glowAmber = Color(0xFFD48A3A),
    glowRose = Color(0xFFC45A70),
    halo = Color(0xFFF0A07A),
    glassFill = Color(0xFFFFFCF8),
    glassStroke = Color(0x1F8A4B28),
    grainAlpha = 0.018f,
    ambientAlpha = 0.08f,
    orbInkFar = Color(0xFFE3CDB9),
    orbInkNear = Color(0xFF6E3219),
    palettes = listOf(
        listOf(Color(0xFFE2724A), Color(0xFFD48A3A), Color(0xFFC45A70)),
        listOf(Color(0xFFE89A6A), Color(0xFFE8B88A), Color(0xFFD4785A)),
        listOf(Color(0xFFD4A03A), Color(0xFFC8882A), Color(0xFFB46A28)),
        listOf(Color(0xFFC06058), Color(0xFFA84858), Color(0xFF8A3850)),
        listOf(Color(0xFFE06040), Color(0xFFD4883A), Color(0xFFC05060)),
    ),
    feelingPalettes = mapOf(
        Feeling.CALM to listOf(Color(0xFFE89A6A), Color(0xFFE8B88A), Color(0xFFD4785A)),
        Feeling.CURIOUS to listOf(Color(0xFFD4A03A), Color(0xFFC8882A), Color(0xFFB46A28)),
        Feeling.PLAYFUL to listOf(Color(0xFFE06040), Color(0xFFD4883A), Color(0xFFC05060)),
        Feeling.TENDER to listOf(Color(0xFFC45A70), Color(0xFFD4808E), Color(0xFFA84860)),
        Feeling.GLAD to listOf(Color(0xFFD8A030), Color(0xFFD48A3A), Color(0xFFE2724A)),
        Feeling.CONCERNED to listOf(Color(0xFF7A5EA0), Color(0xFF6A5A98), Color(0xFF9A5A80)),
        Feeling.WISTFUL to listOf(Color(0xFF5A7AA0), Color(0xFF7A6EA0), Color(0xFF9A6E80)),
        Feeling.HOPEFUL to listOf(Color(0xFFC8A84A), Color(0xFFA8B86A), Color(0xFFD4945A)),
        Feeling.PENSIVE to listOf(Color(0xFF6A7A98), Color(0xFF7A6A90), Color(0xFF5A6A80)),
        Feeling.RELIEVED to listOf(Color(0xFF6AAA88), Color(0xFFA8C490), Color(0xFFD4B07A)),
    ),
)

/** A feeling's orb colours outside Compose, for the home-screen widget. */
/** Her colours outside Compose (the widgets), for the light or dark palette. */
fun herColors(dark: Boolean): HerColors = if (dark) NightHer else DawnHer

fun feelingPalette(feeling: Feeling, dark: Boolean): List<Color> =
    herColors(dark).feelingPalettes.getValue(feeling)

val LocalHerColors = staticCompositionLocalOf { NightHer }

object Her {
    val colors: HerColors
        @Composable
        @ReadOnlyComposable
        get() = LocalHerColors.current
}

/** One variable file: each weight has to be asked for, or they all draw as Normal. */
@OptIn(ExperimentalTextApi::class)
val HerFontFamily = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(R.font.vazirmatn, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** Comfortaa for Latin in her replies; Vazirmatn fills Arabic and Persian glyphs. */
fun herResponseFontFamily(resources: Resources): FontFamily {
    val latin = PlatformFontFamily.Builder(
        PlatformFont.Builder(resources, R.font.comfortaa).setFontVariationSettings("'wght' 400").build(),
    ).build()
    val arabic = PlatformFontFamily.Builder(
        PlatformFont.Builder(resources, R.font.vazirmatn).build(),
    ).build()
    return FontFamily(
        Typeface.CustomFallbackBuilder(latin)
            .addCustomFallback(arabic)
            .setSystemFallback("sans-serif")
            .build(),
    )
}

private val DarkColors = darkColorScheme(
    primary = NightGlow,
    onPrimary = Night,
    primaryContainer = Color(0xFF3A2519),
    onPrimaryContainer = Color(0xFFFFDCC5),
    secondary = NightMute,
    onSecondary = Night,
    secondaryContainer = NightSurfaceHigh,
    onSecondaryContainer = NightInk,
    tertiary = Color(0xFFE57A8A),
    onTertiary = Night,
    tertiaryContainer = Color(0xFF3A2519),
    onTertiaryContainer = Color(0xFFFFDCC5),
    background = Night,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInk,
    surfaceVariant = NightSurfaceHigh,
    onSurfaceVariant = NightMute,
    surfaceContainerLowest = Color(0xFF100B08),
    surfaceContainerLow = Color(0xFF1A130F),
    surfaceContainer = NightSurface,
    surfaceContainerHigh = Color(0xFF261C16),
    surfaceContainerHighest = Color(0xFF30241C),
    outline = Color(0x40F6B26B),
    outlineVariant = Color(0x1FF6B26B),
    error = Color(0xFFF2877A),
    onError = Night,
    scrim = Color(0xCC000000),
    // A snackbar is drawn in the other theme's colours; left unset, Material's stock purple shows through.
    inverseSurface = DawnSurface,
    inverseOnSurface = DawnInk,
    inversePrimary = Terracotta,
)

private val LightColors = lightColorScheme(
    primary = Terracotta,
    onPrimary = DawnSurface,
    primaryContainer = Color(0xFFF7DCCB),
    onPrimaryContainer = Color(0xFF4A2210),
    secondary = DawnMute,
    onSecondary = DawnSurface,
    secondaryContainer = DawnSurfaceHigh,
    onSecondaryContainer = DawnInk,
    tertiary = Color(0xFFB0506A),
    onTertiary = DawnSurface,
    tertiaryContainer = Color(0xFFF7DCCB),
    onTertiaryContainer = Color(0xFF4A2210),
    background = Dawn,
    onBackground = DawnInk,
    surface = DawnSurface,
    onSurface = DawnInk,
    surfaceVariant = DawnSurfaceHigh,
    onSurfaceVariant = DawnMute,
    surfaceContainerLowest = Color(0xFFFFFCF8),
    surfaceContainerLow = Color(0xFFFCF5EE),
    surfaceContainer = Color(0xFFF7EDE3),
    surfaceContainerHigh = DawnSurfaceHigh,
    surfaceContainerHighest = Color(0xFFECDFD0),
    outline = Color(0x40C0643A),
    outlineVariant = Color(0x1FC0643A),
    error = Color(0xFFB4412F),
    onError = Color.White,
    scrim = Color(0x99000000),
    inverseSurface = Color(0xFF261C16),
    inverseOnSurface = NightInk,
    inversePrimary = NightGlow,
)

val ConversationStyle = TextStyle(
    fontFamily = HerFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 19.sp,
    lineHeight = 30.sp,
)

/** Cards and grouped rows. */
val CardShape = RoundedCornerShape(20.dp)

/** Fields, and what sits inside a card. */
val ControlShape = RoundedCornerShape(14.dp)

/** One row of a card drawn row by row, as in a lazy list: only the outer corners are round. */
fun rowShape(first: Boolean, last: Boolean): Shape {
    val top = if (first) 20.dp else 0.dp
    val bottom = if (last) 20.dp else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * The text sizes the screens use: headlineMedium for a screen's title, bodyLarge for content, titleSmall for a
 * section's heading, bodySmall for what sits under or beside content.
 */
private val HerTypography = Typography().let { base ->
    // No tracking: it breaks the joins between Persian letters.
    fun TextStyle.her() = copy(fontFamily = HerFontFamily, letterSpacing = 0.sp)
    base.copy(
        displayLarge = base.displayLarge.her(),
        displayMedium = base.displayMedium.her(),
        displaySmall = base.displaySmall.her(),
        headlineLarge = base.headlineLarge.her(),
        headlineMedium = base.headlineMedium.her().copy(fontWeight = FontWeight.Medium),
        headlineSmall = base.headlineSmall.her(),
        titleLarge = base.titleLarge.her(),
        titleMedium = base.titleMedium.her(),
        titleSmall = base.titleSmall.her(),
        bodyLarge = base.bodyLarge.her(),
        bodyMedium = base.bodyMedium.her(),
        bodySmall = base.bodySmall.her().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.her(),
        labelMedium = base.labelMedium.her().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelSmall = base.labelSmall.her().copy(fontSize = 12.sp),
    )
}

@Composable
fun HerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val reducedMotion = rememberReducedMotion()
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(
        LocalHerColors provides if (dark) NightHer else DawnHer,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = HerTypography,
        ) {
            ProvideOrbClock(content)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
