package dev.kindly.assistant.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kindly.assistant.device.Look
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import dev.kindly.assistant.R
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The look: a plum room lit by the orb's violet, pink and amber; panels lit from within; one peach
// colour that means "chosen". The neutral looks keep graphite and white with the same shapes.
// Every colour below follows the chosen look, so each screen is written once and works in both.

/** The look on screen. Changing it repaints everything that reads the colours below. */
var Shown by mutableStateOf(Look.current)
    private set

fun show(look: Look) {
    Look.current = look
    Shown = look
}

/**
 * How large everything is drawn. Every size in the app is multiplied by this, so text, icons,
 * cards and spacing shrink or grow together and stay in proportion.
 */
enum class Scale(val title: String, val factor: Float) {
    // Regular is the phone's own size, the same as every other app on it. Drawing smaller than
    // that by default made text and icons tiny on phones whose display is already set small.
    COMPACT("Compact", 0.9f),
    REGULAR("Regular", 1.0f),
    LARGE("Large", 1.1f),
}

var Scaled by mutableStateOf(Scale.REGULAR)
    private set

fun rescale(value: Scale) {
    Scaled = value
}

/** What marks the chosen one of several, and what is written on it. */
val Chosen: Color get() = Color(Shown.select)
val OnChosen: Color get() = Color(Shown.onSelect)

/** The one accent colour. */
val Ember: Color get() = Color(Shown.accent)

/** Quieter text: captions and explanations. */
val Mist: Color get() = if (Plum) Color(0xFFB7ABD0) else if (Shown.dark) Color(0xFFA9A9AE) else Color(0xFF6A6675)

/** True in Kindly's own look, the plum room. The other looks keep their neutral greys. */
val Plum: Boolean get() = Shown == Look.MIDNIGHT

/** The main text colour: chalk on a dark room, ink on a light one. */
val Chalk: Color get() = if (Shown.dark) Color.White else Color(0xFF18151F)

/** A faint wash for fills, hairlines and resting states: light on dark, dark on light. */
fun Veil(alpha: Float): Color = if (Shown.dark) Color.White.copy(alpha = alpha) else Color(0xFF18151F).copy(alpha = alpha * 0.85f)

/** Text sitting on a tint of the accent. */
val OnTint: Color get() = Color(Shown.onTint)

/** The symbol on the orb's bright core. */
val Ink: Color get() = Color(Shown.ink)

/** The sweep that runs through the orb, violet to pink. It marks what is yours and what is the main action. */
val Brand: Brush get() = Brush.linearGradient(listOf(Color(Shown.brandFrom), Color(Shown.brandTo)))

/** The same sweep for large words on a dark room: lightened, so it reads clearly. */
val BrandText: Brush
    get() = if (Shown.dark) {
        Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(Color(Shown.brandFrom), Color.White, 0.62f), androidx.compose.ui.graphics.lerp(Color(Shown.brandTo), Color(0xFFFFC38F), 0.7f)))
    } else {
        Brush.horizontalGradient(listOf(Color(Shown.brandFrom), Color(Shown.brandTo)))
    }

private fun scheme(look: Look) = if (look == Look.MIDNIGHT) {
    darkColorScheme(
        primary = Color(look.accent),
        onPrimary = Color(look.onSelect),
        primaryContainer = Color(0xFF3A1B52),
        onPrimaryContainer = Color(0xFFFFE3D0),
        secondary = Color(0xFFEFE8FA),
        onSecondary = Color(0xFF140A22),
        secondaryContainer = Color(0xFF2B1A44),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFFFB020),
        tertiaryContainer = Color(0xFF3A2E12),
        onTertiaryContainer = Color(0xFFFFE2A8),
        background = Color(0xFF140A22),
        onBackground = Color(0xFFF6F1FF),
        surface = Color(0xFF140A22),
        onSurface = Color(0xFFF6F1FF),
        surfaceVariant = Color(0xFF2B1A44),
        onSurfaceVariant = Color(0xFFB7ABD0),
        outline = Color(0xFF7D6E9B),
        outlineVariant = Color(0xFF3A2A57),
        error = Color(0xFFFF7A8A),
        surfaceContainerLowest = Color(0xFF180D29),
        surfaceContainerLow = Color(0xFF1D1032),
        surfaceContainer = Color(0xFF231439),
        surfaceContainerHigh = Color(0xFF2B1A44),
        surfaceContainerHighest = Color(0xFF342052),
    )
} else if (look.dark) {
    darkColorScheme(
        primary = Color(look.accent),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3B1E10),
        onPrimaryContainer = Color(0xFFFFD9C7),
        secondary = Color(0xFFEDEDEF),
        onSecondary = Color(0xFF0E0E0F),
        secondaryContainer = Color(0xFF2B2B2E),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFFFB020),
        tertiaryContainer = Color(0xFF3A2E12),
        onTertiaryContainer = Color(0xFFFFE2A8),
        background = Color(0xFF0E0E0F),
        onBackground = Color(0xFFF5F5F5),
        surface = Color(0xFF0E0E0F),
        onSurface = Color(0xFFF5F5F5),
        surfaceVariant = Color(0xFF2B2B2E),
        onSurfaceVariant = Color(0xFFA9A9AE),
        outline = Color(0xFF6E6E73),
        outlineVariant = Color(0xFF303033),
        error = Color(0xFFFF6B6B),
        surfaceContainerLowest = Color(0xFF19191B),
        surfaceContainerLow = Color(0xFF1D1D1F),
        surfaceContainer = Color(0xFF212124),
        surfaceContainerHigh = Color(0xFF28282B),
        surfaceContainerHighest = Color(0xFF303034),
    )
} else {
    lightColorScheme(
        primary = Color(look.accent),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE1D2),
        onPrimaryContainer = Color(0xFF5C1D02),
        secondary = Color(0xFF2A2633),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFEDE8F2),
        onSecondaryContainer = Color(0xFF18151F),
        tertiary = Color(0xFFB45309),
        tertiaryContainer = Color(0xFFFFEDD0),
        onTertiaryContainer = Color(0xFF5A3200),
        background = Color(0xFFF6F3EF),
        onBackground = Color(0xFF18151F),
        surface = Color(0xFFF6F3EF),
        onSurface = Color(0xFF18151F),
        surfaceVariant = Color(0xFFEAE5EE),
        onSurfaceVariant = Color(0xFF6A6675),
        outline = Color(0xFF9A95A6),
        outlineVariant = Color(0xFFDDD7E2),
        error = Color(0xFFD92D20),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFBF9F7),
        surfaceContainer = Color(0xFFF6F3F1),
        surfaceContainerHigh = Color(0xFFF0ECEF),
        surfaceContainerHighest = Color(0xFFE9E4EA),
    )
}

// Two typefaces. Unbounded, wide and calm, for the few lines that name a screen; Manrope for
// everything that is read, titles of cards and rows included, so lists stay dense and quiet.
@OptIn(ExperimentalTextApi::class)
private fun face(file: Int, weight: Int, drawn: Int = weight) = Font(file, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(drawn)))

// The display face is never drawn heavier than a shade over regular: at its width, bold shouts.
val Display = FontFamily(face(R.font.unbounded, 400), face(R.font.unbounded, 500, drawn = 430), face(R.font.unbounded, 600, drawn = 430), face(R.font.unbounded, 700, drawn = 430))
val Reading = FontFamily(face(R.font.manrope, 400), face(R.font.manrope, 500), face(R.font.manrope, 600), face(R.font.manrope, 700))

private val Type = Typography().let { base ->
    fun TextStyle.display(size: Int) = copy(fontFamily = Display, fontWeight = FontWeight(500), fontSize = size.sp, lineHeight = (size * 1.25).sp, letterSpacing = 0.sp)
    fun TextStyle.reading(weight: Int = 500) = copy(fontFamily = Reading, fontWeight = FontWeight(weight))
    Typography(
        displayLarge = base.displayLarge.display(34), displayMedium = base.displayMedium.display(30), displaySmall = base.displaySmall.display(26),
        headlineLarge = base.headlineLarge.display(24), headlineMedium = base.headlineMedium.display(22), headlineSmall = base.headlineSmall.display(20),
        // A tight scale: 17 / 15 / 14 for titles, 15 / 13 / 12 for reading, 13 / 12 / 11 for labels.
        titleLarge = base.titleLarge.reading(700).copy(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp),
        titleMedium = base.titleMedium.reading(700).copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        titleSmall = base.titleSmall.reading(700).copy(fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
        bodyLarge = base.bodyLarge.reading().copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.reading().copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.reading().copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp),
        labelLarge = base.labelLarge.reading(600).copy(fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
        labelMedium = base.labelMedium.reading(600).copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp),
        labelSmall = base.labelSmall.reading(600).copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.1.sp),
    )
}

/** True when nothing should move: the phone's "remove animations" setting, or a still picture being taken in a test. */
val LocalStill = staticCompositionLocalOf { false }

@Composable
fun KindlyTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val noMotion = remember {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val phone = LocalDensity.current
    val drawn = remember(phone, Scaled) { Density(phone.density * Scaled.factor, phone.fontScale) }
    MaterialTheme(colorScheme = scheme(Shown), typography = Type) {
        // Screens sit on the backdrop, not on a Surface, so the default text colour is set here.
        CompositionLocalProvider(
            LocalDensity provides drawn,
            LocalContentColor provides Chalk,
            LocalStill provides (LocalStill.current || noMotion),
            LocalTextStyle provides Type.bodyLarge,
            content = content,
        )
    }
}

// ---- Motion ----

/** Tappable, and it shows it: the element dips under the finger with a small tick. */
fun Modifier.press(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) 0.96f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    val haptics = LocalHapticFeedback.current
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(source, indication = null, enabled = enabled) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }
}

/** Content that arrives: it fades in while rising a little. [order] staggers neighbours so a screen assembles itself. */
@Composable
fun Rise(order: Int = 0, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (LocalStill.current) {
        Box(modifier) { content() }
        return
    }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order * 55L)
        shown.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 260f))
    }
    Box(
        modifier.graphicsLayer {
            alpha = shown.value.coerceIn(0f, 1f)
            translationY = (1f - shown.value) * 28.dp.toPx()
        },
    ) { content() }
}

// The surfaces, buttons and small parts every screen is built from are in Surfaces.kt.
