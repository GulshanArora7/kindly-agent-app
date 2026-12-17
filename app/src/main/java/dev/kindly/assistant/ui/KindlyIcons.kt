package dev.kindly.assistant.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Kindly's own icons: one family, drawn on a 24 grid with a round 1.8 line. The current tab's
 * icon also gets a soft fill, so "selected" shows in its shape and not only in its colour.
 */
object KindlyIcons {
    private fun icon(name: String, filled: Boolean = false, fill: PathBuilder.() -> Unit = {}, draw: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (filled) {
                path(fill = SolidColor(Color.Black), fillAlpha = 0.30f, pathBuilder = fill)
            }
            path(
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw,
            )
        }.build()

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, false, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, false, -2 * r, 0f)
        close()
    }

    private val home = mutableMapOf<Boolean, ImageVector>()
    private val shield = mutableMapOf<Boolean, ImageVector>()
    private val pulse = mutableMapOf<Boolean, ImageVector>()
    private val sliders = mutableMapOf<Boolean, ImageVector>()

    fun Home(filled: Boolean) = home.getOrPut(filled) {
        icon("home", filled, fill = {
            moveTo(5.5f, 10f); lineTo(12f, 4.6f); lineTo(18.5f, 10f); lineTo(18.5f, 19.5f); lineTo(5.5f, 19.5f); close()
        }) {
            moveTo(3.5f, 11f); lineTo(12f, 4f); lineTo(20.5f, 11f)
            moveTo(5.5f, 9.6f); lineTo(5.5f, 19.5f); lineTo(18.5f, 19.5f); lineTo(18.5f, 9.6f)
            moveTo(10f, 19.5f); lineTo(10f, 14.5f); lineTo(14f, 14.5f); lineTo(14f, 19.5f)
        }
    }

    /** A shield with a tick: the apps Kindly is allowed into. */
    fun Shield(filled: Boolean) = shield.getOrPut(filled) {
        icon("shield", filled, fill = {
            moveTo(12f, 3.5f); lineTo(19f, 6.2f); lineTo(19f, 11.5f)
            curveTo(19f, 15.6f, 16f, 18.8f, 12f, 20.5f)
            curveTo(8f, 18.8f, 5f, 15.6f, 5f, 11.5f); lineTo(5f, 6.2f); close()
        }) {
            moveTo(12f, 3.5f); lineTo(19f, 6.2f); lineTo(19f, 11.5f)
            curveTo(19f, 15.6f, 16f, 18.8f, 12f, 20.5f)
            curveTo(8f, 18.8f, 5f, 15.6f, 5f, 11.5f); lineTo(5f, 6.2f); close()
            moveTo(9f, 12f); lineTo(11.2f, 14.2f); lineTo(15f, 10f)
        }
    }

    /** A heartbeat line: what has happened. */
    fun Pulse(filled: Boolean) = pulse.getOrPut(filled) {
        icon("pulse", filled, fill = {
            moveTo(3f, 12f); lineTo(7f, 12f); lineTo(9.5f, 6f); lineTo(13.5f, 18f); lineTo(16f, 12f); lineTo(21f, 12f)
            lineTo(21f, 20f); lineTo(3f, 20f); close()
        }) {
            moveTo(3f, 12f); lineTo(7f, 12f); lineTo(9.5f, 6f); lineTo(13.5f, 18f); lineTo(16f, 12f); lineTo(21f, 12f)
        }
    }

    fun Sliders(filled: Boolean) = sliders.getOrPut(filled) {
        icon("sliders", filled, fill = {
            dot(9f, 7f, 2.6f); dot(15.5f, 12f, 2.6f); dot(8f, 17f, 2.6f)
        }) {
            moveTo(4f, 7f); lineTo(6.4f, 7f); moveTo(11.6f, 7f); lineTo(20f, 7f)
            moveTo(4f, 12f); lineTo(12.9f, 12f); moveTo(18.1f, 12f); lineTo(20f, 12f)
            moveTo(4f, 17f); lineTo(5.4f, 17f); moveTo(10.6f, 17f); lineTo(20f, 17f)
            dot(9f, 7f, 2.6f); dot(15.5f, 12f, 2.6f); dot(8f, 17f, 2.6f)
        }
    }

    val ChevronRight: ImageVector by lazy { icon("chevron-right") { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) } }
    val ChevronDown: ImageVector by lazy { icon("chevron-down") { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) } }
    val Back: ImageVector by lazy { icon("back") { moveTo(14.5f, 6f); lineTo(8.5f, 12f); lineTo(14.5f, 18f) } }
    val Plus: ImageVector by lazy { icon("plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) } }
    val Check: ImageVector by lazy { icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) } }
    val Close: ImageVector by lazy { icon("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) } }
    val Send: ImageVector by lazy {
        icon("send") {
            moveTo(4.5f, 11.5f); lineTo(19.5f, 4.5f); lineTo(14f, 19.5f); lineTo(11.4f, 12.6f); close()
            moveTo(11.4f, 12.6f); lineTo(19.5f, 4.5f)
        }
    }
    val Warning: ImageVector by lazy {
        icon("warning") {
            moveTo(12f, 4.5f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close()
            moveTo(12f, 10f); lineTo(12f, 14f); moveTo(12f, 16.8f); lineTo(12f, 16.9f)
        }
    }

    /** An open eye: looks only. */
    val Eye: ImageVector by lazy {
        icon("eye") {
            moveTo(2.8f, 12f); curveTo(5f, 7.8f, 8.3f, 6f, 12f, 6f); curveTo(15.7f, 6f, 19f, 7.8f, 21.2f, 12f)
            curveTo(19f, 16.2f, 15.7f, 18f, 12f, 18f); curveTo(8.3f, 18f, 5f, 16.2f, 2.8f, 12f); close()
            dot(12f, 12f, 2.8f)
        }
    }

    /** A pointer: navigates by tapping and scrolling. */
    val Pointer: ImageVector by lazy {
        icon("pointer") {
            moveTo(6f, 4f); lineTo(6f, 17.5f); lineTo(9.4f, 14.4f); lineTo(11.6f, 19.6f); lineTo(14f, 18.6f); lineTo(11.8f, 13.5f); lineTo(16.5f, 13.2f); close()
        }
    }

    /** A pen stroke: may also type. */
    val Pen: ImageVector by lazy {
        icon("pen") {
            moveTo(4.5f, 19.5f); lineTo(5.3f, 15.6f); lineTo(15.8f, 5.1f); lineTo(19.9f, 9.2f); lineTo(9.4f, 19.7f); close()
            moveTo(13.8f, 7.1f); lineTo(17.9f, 11.2f)
        }
    }

    val Bolt: ImageVector by lazy {
        icon("bolt") {
            moveTo(13.2f, 3.5f); lineTo(6f, 13.4f); lineTo(11.6f, 13.4f); lineTo(10.8f, 20.5f); lineTo(18f, 10.6f); lineTo(12.4f, 10.6f); close()
        }
    }

    val Mic: ImageVector by lazy {
        icon("mic") {
            moveTo(9.5f, 6.5f); arcToRelative(2.5f, 2.5f, 0f, false, true, 5f, 0f); lineTo(14.5f, 11.5f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, -5f, 0f); close()
            moveTo(6.5f, 11f); curveTo(6.5f, 14.6f, 8.9f, 16.6f, 12f, 16.6f); curveTo(15.1f, 16.6f, 17.5f, 14.6f, 17.5f, 11f)
            moveTo(12f, 16.6f); lineTo(12f, 20f)
        }
    }
}
