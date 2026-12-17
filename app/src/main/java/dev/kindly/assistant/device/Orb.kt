package dev.kindly.assistant.device

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * How loud the voice being listened to is right now, from 0 to 1. Whatever is recording reports
 * it and the orb reads it, so the orb can be seen to hear. It is only a loudness figure; no
 * sound is kept here.
 */
object VoiceLevel {
    @Volatile private var level = 0f
    @Volatile private var at = 0L

    /** From raw microphone samples. */
    fun report(pcm: ShortArray, length: Int) {
        if (length <= 0) return
        var sum = 0.0
        for (i in 0 until length) sum += pcm[i].toDouble() * pcm[i]
        val decibels = 20 * log10(kotlin.math.sqrt(sum / length) + 1.0)
        set(((decibels - 40) / 34).toFloat())
    }

    /** From the phone's own speech service, which reports roughly -2 to 10. */
    fun reportDecibels(rms: Float) = set((rms + 2f) / 12f)

    private fun set(value: Float) {
        level = value.coerceIn(0f, 1f)
        at = System.nanoTime()
    }

    /** The latest level, falling back to silence when nothing has reported for a moment. */
    fun now(): Float = if (System.nanoTime() - at > 300_000_000L) 0f else level
}

/**
 * Says when the app itself needs the microphone to itself, for example while the owner records
 * their voice. Hands-free listening steps aside while this is set, so it neither wakes at its
 * own name nor keeps the microphone from the recording.
 */
object MicUse {
    @Volatile var reserved = false
}

/**
 * A colour theme. Every colour that gives Kindly its character comes from here, so the screens
 * inside the app and the orb over other apps always match. Greys and white are the same in all.
 */
enum class Look(
    val title: String,
    /** True for light text on a dark room, false for dark text on a light one. */
    val dark: Boolean,
    /** The one accent: switches, labels, chosen options. */
    val accent: Int,
    /** Text sitting on a tint of the accent. */
    val onTint: Int,
    /** The sweep used for the owner's words and the main action. */
    val brandFrom: Int,
    val brandTo: Int,
    /** The orb's three shapes, outermost first. */
    val orb: IntArray,
    /** The orb's bright core: centre, middle, edge. */
    val core: IntArray,
    /** The symbol drawn on the core. */
    val ink: Int,
    /** Soft light in the room behind everything. */
    val glow: IntArray,
    /** The room itself, top to bottom. */
    val room: IntArray,
    /** What marks the chosen one of several: a chip, a tick, the current tab. */
    val select: Int,
    /** Text and ticks drawn on [select]. */
    val onSelect: Int,
) {
    MIDNIGHT(
        "Plum", dark = true, accent = 0xFFFFB27A.toInt(), onTint = 0xFFFFD9BE.toInt(), brandFrom = 0xFF7C3AED.toInt(), brandTo = 0xFFD62F7A.toInt(),
        orb = intArrayOf(0xFF7C3AED.toInt(), 0xFFFF3D81.toInt(), 0xFFFF9A3D.toInt()),
        core = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE6F0.toInt(), 0xFFFFB0CF.toInt()), ink = 0xFF3A0B3F.toInt(),
        glow = intArrayOf(0xFF7C3AED.toInt(), 0xFFE0338A.toInt(), 0xFFFF8A3D.toInt()),
        room = intArrayOf(0xFF0C0613.toInt(), 0xFF140A22.toInt(), 0xFF21103A.toInt()),
        select = 0xFFFFB27A.toInt(), onSelect = 0xFF2B0B22.toInt(),
    ),
    DARK(
        "Ember", dark = true, accent = 0xFFFF5B14.toInt(), onTint = 0xFFFFD9C7.toInt(), brandFrom = 0xFFCF430C.toInt(), brandTo = 0xFFD02A6E.toInt(),
        orb = intArrayOf(0xFF7C3AED.toInt(), 0xFFFF3D81.toInt(), 0xFFFF7A2E.toInt()),
        core = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE1CC.toInt(), 0xFFFF9A5C.toInt()), ink = 0xFF3B0D02.toInt(),
        glow = intArrayOf(0xFF6D28D9.toInt(), 0xFFFF3D81.toInt(), 0xFFFF5B14.toInt()),
        room = intArrayOf(0xFF1B1B1D.toInt(), 0xFF0E0E0F.toInt(), 0xFF131314.toInt()),
        select = 0xFFFF5B14.toInt(), onSelect = 0xFFFFFFFF.toInt(),
    ),
    LIGHT(
        "Light", dark = false, accent = 0xFFEB4F0C.toInt(), onTint = 0xFF8A2E06.toInt(), brandFrom = 0xFFCF430C.toInt(), brandTo = 0xFFD02A6E.toInt(),
        orb = intArrayOf(0xFF8B5CF6.toInt(), 0xFFFF4D8D.toInt(), 0xFFFF7A2E.toInt()),
        core = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE9DA.toInt(), 0xFFFFA76B.toInt()), ink = 0xFF3B0D02.toInt(),
        glow = intArrayOf(0xFFA78BFA.toInt(), 0xFFFF8FB3.toInt(), 0xFFFFA25E.toInt()),
        room = intArrayOf(0xFFFCF9F5.toInt(), 0xFFF6F3EF.toInt(), 0xFFF3EEF5.toInt()),
        select = 0xFFEB4F0C.toInt(), onSelect = 0xFFFFFFFF.toInt(),
    ),
    ;

    companion object {
        /** The look in use. Set when the app or the assistant starts, and when the owner picks another. */
        @Volatile var current: Look = MIDNIGHT

        fun named(name: String?): Look = entries.firstOrNull { it.name == name } ?: MIDNIGHT
    }
}

/** The same colour at another strength, from 0 to 255. */
private fun Int.faded(alpha: Int): Int = (this and 0x00FFFFFF) or (alpha shl 24)

/**
 * Draws Kindly's orb: three soft, slowly turning shapes of warm light around a bright core. The
 * shapes swell with the voice while listening, and two arcs circle it while it works. The same
 * drawing is used inside the app and over other apps, so Kindly looks like one thing everywhere.
 */
class OrbPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    /**
     * [phase] runs from 0 to 1 and loops; [level] is the voice loudness from 0 to 1;
     * [density] scales line widths.
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, r: Float, mode: BubbleMode, phase: Float, level: Float, density: Float) {
        val turn = (2 * PI * phase).toFloat()
        val listening = mode == BubbleMode.LISTENING
        val working = mode == BubbleMode.WORKING
        val energy = when {
            listening -> 0.25f + 0.75f * level
            working -> 0.45f
            else -> 0.12f
        }
        val breath = 1f + 0.03f * sin(turn * 2)

        // The glow it throws on what is behind it.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        val reach = r * (0.86f + 0.14f * energy)
        val look = Look.current
        paint.shader = RadialGradient(cx, cy, reach, intArrayOf(look.orb[2].faded(0x70), look.orb[1].faded(0x2E), look.orb[1].faded(0)), floatArrayOf(0.3f, 0.68f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, reach, paint)
        paint.shader = null

        // Three shapes of light, each wobbling and turning at its own pace.
        for (i in 0 until 3) {
            val base = r * BASE[i] * breath
            val wobble = (0.035f + 0.11f * energy) * (1f + 0.2f * i)
            val spin = turn * SPIN[i]
            path.rewind()
            for (step in 0..POINTS) {
                val angle = (2 * PI * step / POINTS).toFloat()
                val radius = base * (1f + wobble * sin(3 * angle + spin + i * 2.1f) + wobble * 0.6f * sin(5 * angle - spin * 2 + i))
                val x = cx + radius * cos(angle)
                val y = cy + radius * sin(angle)
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            paint.shader = RadialGradient(
                cx + base * 0.25f * cos(spin + i), cy + base * 0.25f * sin(spin + i), base * 1.25f,
                intArrayOf(look.orb[i].faded(INNER[i]), look.orb[i].faded(OUTER[i])), null, Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
        paint.shader = null

        // A glassy highlight high on the left, so the orb reads as a lit sphere and not a flat blob.
        paint.shader = RadialGradient(
            cx - r * 0.24f, cy - r * 0.30f, r * 0.42f,
            intArrayOf(Color.argb(70, 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx - r * 0.24f, cy - r * 0.30f, r * 0.42f, paint)
        paint.shader = null

        if (working) {
            // Two arcs circling: it is busy, and tapping stops it.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * density
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = look.core[1].faded(0xE6)
            val ring = r * 0.72f
            box.set(cx - ring, cy - ring, cx + ring, cy + ring)
            canvas.drawArc(box, phase * 1440f, 80f, false, paint)
            canvas.drawArc(box, phase * 1440f + 180f, 80f, false, paint)
            paint.style = Paint.Style.FILL
        }

        // The bright core.
        val core = r * (0.30f + 0.05f * energy) * breath
        paint.color = Color.WHITE
        paint.shader = RadialGradient(
            cx - core * 0.25f, cy - core * 0.3f, core * 1.4f,
            look.core, floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, core, paint)
        paint.shader = null

        // Kindly's K in the middle. While it works, the place is taken by the stop sign instead.
        if (!working) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = core * 0.24f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = look.ink
            path.rewind()
            path.moveTo(cx - core * 0.26f, cy - core * 0.44f)
            path.lineTo(cx - core * 0.26f, cy + core * 0.44f)
            path.moveTo(cx + core * 0.32f, cy - core * 0.44f)
            path.lineTo(cx - core * 0.08f, cy)
            path.lineTo(cx + core * 0.32f, cy + core * 0.44f)
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private companion object {
        const val POINTS = 72
        val BASE = floatArrayOf(0.74f, 0.62f, 0.50f)
        val SPIN = floatArrayOf(1f, -2f, 3f)
        // How solid each shape is at its centre and at its edge.
        val INNER = intArrayOf(0xCC, 0xD9, 0xF2)
        val OUTER = intArrayOf(0x59, 0x80, 0xBF)
    }
}
