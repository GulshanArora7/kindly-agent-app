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
        paint.shader = RadialGradient(cx, cy, reach, intArrayOf(0x70FF5B14, 0x2EFF3D81, 0x00FF3D81), floatArrayOf(0.3f, 0.68f, 1f), Shader.TileMode.CLAMP)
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
                intArrayOf(INNER[i], OUTER[i]), null, Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
        paint.shader = null

        if (working) {
            // Two arcs circling: it is busy, and tapping stops it.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * density
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = 0xE6FFE3D1.toInt()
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
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE1CC.toInt(), 0xFFFF9A5C.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, core, paint)
        paint.shader = null
    }

    private companion object {
        const val POINTS = 72
        val BASE = floatArrayOf(0.74f, 0.62f, 0.50f)
        val SPIN = floatArrayOf(1f, -2f, 3f)
        val INNER = intArrayOf(0xCC7C3AED.toInt(), 0xD9FF3D81.toInt(), 0xF2FF7A2E.toInt())
        val OUTER = intArrayOf(0x597C3AED, 0x80FF3D81.toInt(), 0xBFFF5B14.toInt())
    }
}
