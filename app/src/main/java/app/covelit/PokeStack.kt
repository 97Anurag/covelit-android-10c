package app.covelit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Pokes as one stack of round pictures: the strongest poke in front (drawn last, on the left), the others behind it.
 * Each has a ring in its level colour; the front one also has a small L / M / H badge. Used by the app's top bar
 * and the home-screen widget.
 */
object PokeStack {
    fun sorted(pokes: List<Poke>) = pokes.sortedWith(compareByDescending<Poke> { it.level }.thenByDescending { it.updatedAt })

    /** [sizePx] is the height; the width grows by about half a picture for each poke behind. Up to 4 show. */
    fun bitmap(context: Context, pokes: List<Poke>, sizePx: Int, onLoaded: (() -> Unit)? = null): Bitmap {
        val list = sorted(pokes).take(4)
        val step = (sizePx * 0.52f).toInt()
        val out = Bitmap.createBitmap(sizePx + step * (list.size - 1).coerceAtLeast(0), sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val ring = sizePx * 0.09f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var missing = false
        // Back to front: the last drawn (front) is the strongest, at the left.
        for (i in list.indices.reversed()) {
            val poke = list[i]
            val left = i * step.toFloat()
            val r = RectF(left, 0f, left + sizePx, sizePx.toFloat())
            // a dark gap ring keeps each picture apart from the one behind it
            p.style = Paint.Style.FILL
            p.color = 0xFF140A05.toInt()
            c.drawOval(r, p)
            val inner = RectF(r.left + ring * 1.6f, r.top + ring * 1.6f, r.right - ring * 1.6f, r.bottom - ring * 1.6f)
            val face = Avatars.cached(context, poke.otherId, poke.otherDpUrl, 256)
            if (face == null && poke.otherDpUrl.startsWith("https://")) missing = true
            if (face != null) c.drawBitmap(face, null, inner, p) else Avatars.drawInitials(c, inner, Avatars.initials(poke.otherName), TeamStatus.levelColor(poke.level))
            p.style = Paint.Style.STROKE
            p.strokeWidth = ring
            p.color = TeamStatus.levelColor(poke.level)
            c.drawOval(RectF(r.left + ring, r.top + ring, r.right - ring, r.bottom - ring), p)
            if (i > 0) { // dim the ones behind a little
                p.style = Paint.Style.FILL
                p.color = 0x44000000
                c.drawOval(inner, p)
            }
        }
        list.firstOrNull()?.let { top -> badge(c, sizePx, top.level) }
        if (missing && onLoaded != null) {
            // Fetch the pictures once, then draw again.
            var left = list.count { it.otherDpUrl.startsWith("https://") }
            list.filter { it.otherDpUrl.startsWith("https://") }.forEach { poke ->
                Avatars.loadAsync(context, poke.otherId, poke.otherDpUrl, 256) { if (--left == 0) onLoaded() }
            }
        }
        return out
    }

    private fun badge(c: Canvas, size: Int, level: Int) {
        val d = size * 0.40f
        val r = RectF(size - d, size - d, size.toFloat(), size.toFloat())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF140A05.toInt(); c.drawOval(r, p)
        val inset = d * 0.12f
        p.color = TeamStatus.levelColor(level); c.drawOval(RectF(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset), p)
        p.color = 0xFF140A05.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        p.textSize = d * 0.55f
        c.drawText(when (level) { 1 -> "L"; 2 -> "M"; else -> "H" }, r.centerX(), r.centerY() - (p.descent() + p.ascent()) / 2, p)
    }
}
