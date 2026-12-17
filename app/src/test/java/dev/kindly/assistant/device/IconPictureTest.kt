package dev.kindly.assistant.device

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import dev.kindly.assistant.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws the real launcher icon, from the same files the phone uses, at three sizes to
 * build/screenshots/icon.png. An icon has to read at the size of a thumbnail, not only when large.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class IconPictureTest {
    @Test
    fun `the launcher icon draws at every size`() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val sizes = listOf(432, 192, 96, 48)
        val gap = 36
        val sheet = Bitmap.createBitmap(sizes.sum() + gap * (sizes.size + 1), sizes.max() + gap * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF3A3A42.toInt())
        var x = gap
        for (size in sizes) {
            // A phone shows the middle two-thirds of each layer, cut to a rounded shape.
            val full = (size * 108f / 72f).toInt()
            val layer = Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888)
            val draw = Canvas(layer)
            for (id in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
                app.getDrawable(id)!!.apply { setBounds(0, 0, full, full) }.draw(draw)
            }
            val inset = (full - size) / 2
            val icon = Bitmap.createBitmap(layer, inset, inset, size, size)
            val y = gap + (sizes.max() - size) / 2
            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(RectF(x.toFloat(), y.toFloat(), (x + size).toFloat(), (y + size).toFloat()), size * 0.235f, size * 0.235f, Path.Direction.CW) })
            canvas.drawBitmap(icon, x.toFloat(), y.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            x += size + gap
        }
        val out = File("build/screenshots/icon.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.length() > 2000)
    }
}
