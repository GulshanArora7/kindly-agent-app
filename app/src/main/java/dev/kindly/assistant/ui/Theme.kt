package dev.kindly.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

// The look: graphite, frosted glass panels, and a single hot accent used only where it matters.
val Night = Color(0xFF0E0E0F)
val Ember = Color(0xFFFF5B14)
val Mist = Color(0xFFA9A9AE)

private val Graphite = darkColorScheme(
    primary = Ember,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3B1E10),
    onPrimaryContainer = Color(0xFFFFD9C7),
    secondary = Color(0xFFEDEDEF),
    onSecondary = Night,
    secondaryContainer = Color(0xFF2B2B2E),
    onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFB020),
    tertiaryContainer = Color(0xFF3A2E12),
    onTertiaryContainer = Color(0xFFFFE2A8),
    background = Night,
    onBackground = Color(0xFFF5F5F5),
    surface = Night,
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF2B2B2E),
    onSurfaceVariant = Mist,
    outline = Color(0xFF6E6E73),
    outlineVariant = Color(0xFF303033),
    error = Color(0xFFFF6B6B),
    surfaceContainerLowest = Color(0xFF19191B),
    surfaceContainerLow = Color(0xFF1D1D1F),
    surfaceContainer = Color(0xFF212124),
    surfaceContainerHigh = Color(0xFF28282B),
    surfaceContainerHighest = Color(0xFF303034),
)

// Two typefaces: Sora for anything that should be noticed, Manrope for anything that should be read.
@OptIn(ExperimentalTextApi::class)
private fun face(file: Int, weight: Int) = Font(file, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Display = FontFamily(face(R.font.sora, 400), face(R.font.sora, 600), face(R.font.sora, 700))
val Reading = FontFamily(face(R.font.manrope, 400), face(R.font.manrope, 500), face(R.font.manrope, 600), face(R.font.manrope, 700))

private val Type = Typography().let { base ->
    fun TextStyle.display(weight: Int = 600, tighten: Double = -0.02) =
        copy(fontFamily = Display, fontWeight = FontWeight(weight), letterSpacing = (fontSize.value * tighten).sp)
    fun TextStyle.reading(weight: Int = 500) = copy(fontFamily = Reading, fontWeight = FontWeight(weight))
    Typography(
        displayLarge = base.displayLarge.display(), displayMedium = base.displayMedium.display(), displaySmall = base.displaySmall.display(),
        headlineLarge = base.headlineLarge.display(), headlineMedium = base.headlineMedium.display(), headlineSmall = base.headlineSmall.display(),
        titleLarge = base.titleLarge.display(), titleMedium = base.titleMedium.display(tighten = -0.01), titleSmall = base.titleSmall.display(tighten = 0.0),
        bodyLarge = base.bodyLarge.reading(), bodyMedium = base.bodyMedium.reading(), bodySmall = base.bodySmall.reading(),
        labelLarge = base.labelLarge.reading(600), labelMedium = base.labelMedium.reading(600), labelSmall = base.labelSmall.reading(600),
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
    MaterialTheme(colorScheme = Graphite, typography = Type) {
        // Screens sit on the backdrop, not on a Surface, so the default text colour is set here.
        CompositionLocalProvider(
            LocalContentColor provides Color(0xFFF5F5F5),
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

// ---- The building blocks every tab is made from ----

/** The room everything sits in: graphite with soft light from above, a little warmth below, and a fine dot texture. */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B1B1D), Night, Color(0xFF131314))))) {
        val w = size.width
        val h = size.height
        val top = Offset(w * 0.78f, h * 0.10f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), top, w * 0.9f), w * 0.9f, top)
        val low = Offset(w * 0.12f, h * 0.92f)
        drawCircle(Brush.radialGradient(listOf(Ember.copy(alpha = 0.13f), Color.Transparent), low, w * 0.8f), w * 0.8f, low)
        // A trace of the orb's colours in every room, so the whole app feels lit by it.
        val side = Offset(w * 0.02f, h * 0.30f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF6D28D9).copy(alpha = 0.16f), Color.Transparent), side, w * 0.85f), w * 0.85f, side)
        val far = Offset(w * 0.98f, h * 0.62f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFF3D81).copy(alpha = 0.09f), Color.Transparent), far, w * 0.7f), w * 0.7f, far)
        val step = 16.dp.toPx()
        var y = step
        while (y < h) {
            var x = step
            while (x < w) {
                drawCircle(Color.White.copy(alpha = 0.035f), 1.dp.toPx(), Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

/** Frosted glass: brighter at the top edge, as if lit from above. Use [lifted] for a panel sitting on another panel. */
fun Modifier.glass(radius: Dp = 26.dp, lifted: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius)
    val fill = if (lifted) listOf(Color.White.copy(alpha = 0.17f), Color.White.copy(alpha = 0.08f))
    else listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.04f))
    return this
        // A soft shadow underneath, so panels sit above the room instead of being painted on it.
        .drawBehind {
            val r = radius.toPx()
            for (i in 1..4) {
                val grow = i * 2.dp.toPx()
                drawRoundRect(
                    Color.Black.copy(alpha = 0.05f),
                    topLeft = Offset(-grow / 2, grow),
                    size = Size(size.width + grow, size.height + grow / 2),
                    cornerRadius = CornerRadius(r + grow),
                )
            }
        }
        .clip(shape)
        .background(Brush.verticalGradient(fill))
        // A sheen across the top third, like light catching the glass.
        .drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent), endY = size.height * 0.4f))
        }
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.04f))), shape)
}

/** The top of a tab: a quiet label, one large light-weight line, and an optional row of chips. */
@Composable
fun Hero(
    eyebrow: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelMedium, color = Ember, letterSpacing = 1.6.sp)
        Text(
            title, color = Color.White, fontFamily = Display, fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 26.sp else 38.sp, lineHeight = if (compact) 32.sp else 42.sp, letterSpacing = (-0.8).sp,
        )
        if (!compact) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Mist)
        content()
    }
}

@Composable
fun HeroPill(text: String) {
    Box(Modifier.glass(radius = 50.dp, lifted = true).padding(horizontal = 14.dp, vertical = 7.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Rise(modifier = modifier) {
        Column(Modifier.fillMaxWidth().glass().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            content()
        }
    }
}

/** A switch in the house style: the knob itself lights up orange when on. */
@Composable
fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Color.White)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Mist)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ember,
                checkedTrackColor = Color.White.copy(alpha = 0.14f),
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color(0xFF8A8A8F),
                uncheckedTrackColor = Color.White.copy(alpha = 0.07f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** The launcher icon of an installed app, or a glass tile with its initial when it cannot be loaded. */
@Composable
fun AppIcon(pkg: String, label: String, size: Dp) {
    val context = LocalContext.current
    val bitmap = remember(pkg) {
        runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(120, 120).asImageBitmap() }.getOrNull()
    }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size).clip(RoundedCornerShape(size / 3.4f)))
    } else {
        Box(Modifier.size(size).glass(radius = size / 3.4f, lifted = true), contentAlignment = Alignment.Center) {
            Text(label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
    }
}

/** A round glass button for secondary actions. */
@Composable
fun GlassDot(size: Dp = 44.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(size).glass(radius = size, lifted = true), contentAlignment = Alignment.Center) { content() }
}

/** A small status light. */
@Composable
fun Lamp(on: Boolean) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) Ember else Color(0xFF8A8A8F)))
}
