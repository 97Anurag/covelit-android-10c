package app.covelit

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/**
 * The Covelit themes, the same on the phone, the widget and the PC (Settings › Theme). [motif] is a faint picture over
 * the gradient (mountains, flowers, a tech grid), kept light so text, badges and the High/Med/Low colours stay readable.
 */
data class CovelitTheme(
    val key: String, val name: String, val top: Int, val mid: Int, val bottom: Int, val accent: Int,
    val motif: Int = 0, val widgetBackground: Int = R.drawable.widget_bg,
) {
    val accentSoft get() = (accent and 0x00FFFFFF) or 0x33000000

    /** Text on an accent-coloured button: dark on light accents (Yellow Flower, Minimal B&W), else white. */
    val onAccent: Int get() {
        val r = (accent shr 16) and 0xFF; val g = (accent shr 8) and 0xFF; val b = accent and 0xFF
        return if ((0.2126 * r + 0.7152 * g + 0.0722 * b) / 255 > 0.55) 0xFF141414.toInt() else 0xFFFFFFFF.toInt()
    }

    /**
     * The Horus logo's colour on this theme: white on dark backgrounds, near-black on light ones, so the white
     * mark never disappears. (All the themes shipped now have dark backgrounds, so it is white everywhere.)
     */
    val logoColor: Int get() {
        fun lum(c: Int) = (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)) / 255
        return if ((lum(top) + lum(mid) + lum(bottom)) / 3 > 0.55) 0xFF1A1A1A.toInt() else 0xF2FFFFFF.toInt()
    }

    companion object {
        val ALL = listOf(
            CovelitTheme("copper", "Warm Copper", 0xFF8A4B24.toInt(), 0xFF4A2614.toInt(), 0xFF1A0F0A.toInt(), 0xFFE0904A.toInt()),
            CovelitTheme("blue_mountains", "Blue Mountains", 0xFF3A73C4.toInt(), 0xFF1B3F7A.toInt(), 0xFF0B1C3C.toInt(), 0xFF8CC4FF.toInt(),
                R.drawable.motif_mountains, R.drawable.widget_bg_blue_mountains),
            CovelitTheme("yellow_flower", "Yellow Flower", 0xFF6B4E0A.toInt(), 0xFF3D2C06.toInt(), 0xFF1A1203.toInt(), 0xFFFFCC33.toInt(),
                R.drawable.motif_flowers, R.drawable.widget_bg_yellow_flower),
            CovelitTheme("techie", "Techie", 0xFF0B1A2A.toInt(), 0xFF071220.toInt(), 0xFF020509.toInt(), 0xFF00E5FF.toInt(),
                R.drawable.motif_tech, R.drawable.widget_bg_techie),
            CovelitTheme("minimal_bw", "Minimal B&W", 0xFF1A1A1A.toInt(), 0xFF0C0C0C.toInt(), 0xFF000000.toInt(), 0xFFF2F2F2.toInt(),
                0, R.drawable.widget_bg_minimal_bw),
            CovelitTheme("midnight", "Midnight Blue", 0xFF2B3F86.toInt(), 0xFF16224D.toInt(), 0xFF070B1F.toInt(), 0xFF6E95FF.toInt(),
                0, R.drawable.widget_bg_midnight),
            CovelitTheme("sunset", "Sunset", 0xFFA3402A.toInt(), 0xFF5C1B3A.toInt(), 0xFF1F0A1A.toInt(), 0xFFFF8A5B.toInt(),
                0, R.drawable.widget_bg_sunset),
            CovelitTheme("emerald", "Emerald", 0xFF17694C.toInt(), 0xFF0B3A2B.toInt(), 0xFF03120D.toInt(), 0xFF3DDC97.toInt(),
                0, R.drawable.widget_bg_emerald),
            CovelitTheme("classic", "Classic Dark", 0xFF1C1C1E.toInt(), 0xFF0B0B0C.toInt(), 0xFF000000.toInt(), 0xFF0A84FF.toInt(),
                0, R.drawable.widget_bg_classic),
        )

        fun of(key: String) = ALL.firstOrNull { it.key == key } ?: ALL[0]

        /** Each motif is read once (they are large). */
        private val motifs = HashMap<Int, android.graphics.Bitmap>()
    }

    /** Background gradient (dimmed at the top so text stays readable) with the motif, and every view tagged "accent" or "accent_text". */
    fun apply(activity: Activity, root: View) {
        activity.window.decorView.background = background(activity)
        tint(root)
    }

    fun background(context: Context): Drawable {
        val gradient = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(blend(top, bottom, 0.45f), mid, bottom))
        if (motif == 0) return gradient
        val bitmap = motifs.getOrPut(motif) { android.graphics.BitmapFactory.decodeResource(context.resources, motif) }
        val picture = BitmapDrawable(context.resources, bitmap).apply { gravity = Gravity.FILL }
        return LayerDrawable(arrayOf(gradient, picture))
    }

    fun tint(root: View) {
        // Warm Copper keeps the original copper drawables (gradient buttons).
        when (root.tag) {
            "accent" -> {
                root.backgroundTintList = if (key == "copper") null else ColorStateList.valueOf(accent)
                (root as? TextView)?.setTextColor(if (key == "copper") 0xFFFFFFFF.toInt() else onAccent)
            }
            "accent_soft" -> root.backgroundTintList = if (key == "copper") null else ColorStateList.valueOf(accentSoft)
            "accent_text" -> (root as? TextView)?.setTextColor(accent)
            "horus_logo" -> (root as? ImageView)?.imageTintList = ColorStateList.valueOf(logoColor)
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) tint(root.getChildAt(i))
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt() shl s
        return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
    }
}
