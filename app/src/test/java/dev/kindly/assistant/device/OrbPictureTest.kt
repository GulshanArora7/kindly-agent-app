package dev.kindly.assistant.device

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the orb in each state to app/build/screenshots/orb.png, so it can be looked at without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class OrbPictureTest {
    @Test
    fun `the orb draws in every state`() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val size = 336
        val states = listOf(Triple(BubbleMode.LISTENING, 0.15f, 0.1f), Triple(BubbleMode.LISTENING, 0.6f, 0.9f), Triple(BubbleMode.WORKING, 0.2f, 0f), Triple(BubbleMode.MESSAGE, 0f, 0f))
        val sheet = Bitmap.createBitmap(size * states.size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF17171A.toInt())
        states.forEachIndexed { i, (mode, at, voice) ->
            val orb = OrbView(app, 3f)
            orb.show(mode)
            orb.freeze(at, voice)
            orb.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
            orb.layout(0, 0, size, size)
            canvas.save()
            canvas.translate((i * size).toFloat(), 0f)
            orb.draw(canvas)
            canvas.restore()
        }
        val out = File("build/screenshots/orb.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The centre of each orb is painted, not left as background.
        states.indices.forEach { i -> assertTrue(sheet.getPixel(i * size + size / 2, size / 2 + 40) != 0xFF17171A.toInt()) }
    }
}
