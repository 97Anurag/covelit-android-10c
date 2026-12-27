package app.covelit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Draws the slim Red / Yellow / Green bar, each part sized by unfinished tasks. */
object BarRenderer {
    val HIGH = Color.rgb(0xFF, 0x5C, 0x52)
    val MEDIUM = Color.rgb(0xFF, 0xD6, 0x0A)
    val LOW = Color.rgb(0x30, 0xD1, 0x58)
    private val TRACK = Color.argb(0x2E, 0xFF, 0xFF, 0xFF)

    fun color(p: Priority) = when (p) { Priority.High -> HIGH; Priority.Medium -> MEDIUM; Priority.Low -> LOW }

    fun bitmap(context: Context, widthPx: Int, heightPx: Int, counts: PriorityCounts): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(8), heightPx.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), bmp.width.toFloat(), bmp.height.toFloat(), counts, context.resources.displayMetrics.density)
        return bmp
    }

    fun draw(canvas: Canvas, w: Float, h: Float, counts: PriorityCounts, density: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = h / 2f
        val outline = RectF(0f, 0f, w, h)

        paint.color = TRACK
        canvas.drawRoundRect(outline, r, r, paint)
        if (counts.total == 0) return

        val parts = listOf(counts.high to HIGH, counts.medium to MEDIUM, counts.low to LOW).filter { it.first > 0 }
        val gap = 2f * density
        val usable = w - gap * (parts.size - 1)

        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(outline, r, r, Path.Direction.CW) })
        var x = 0f
        parts.forEachIndexed { i, (n, c) ->
            val segW = if (i == parts.lastIndex) w - x else usable * n / counts.total
            paint.color = c
            canvas.drawRect(x, 0f, x + segW, h, paint)
            x += segW + gap
        }
        canvas.restore()
    }
}
