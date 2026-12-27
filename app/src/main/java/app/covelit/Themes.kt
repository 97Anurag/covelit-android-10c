package app.covelit

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** The same five themes as Covelit PC (Settings › Theme). */
data class CovelitTheme(val key: String, val name: String, val top: Int, val mid: Int, val bottom: Int, val accent: Int) {
    val accentSoft get() = (accent and 0x00FFFFFF) or 0x33000000

    companion object {
        val ALL = listOf(
            CovelitTheme("copper", "Warm Copper", 0xFF8A4B24.toInt(), 0xFF4A2614.toInt(), 0xFF1A0F0A.toInt(), 0xFFE0904A.toInt()),
            CovelitTheme("midnight", "Midnight Blue", 0xFF2B3F86.toInt(), 0xFF16224D.toInt(), 0xFF070B1F.toInt(), 0xFF6E95FF.toInt()),
            CovelitTheme("sunset", "Sunset", 0xFFA3402A.toInt(), 0xFF5C1B3A.toInt(), 0xFF1F0A1A.toInt(), 0xFFFF8A5B.toInt()),
            CovelitTheme("emerald", "Emerald", 0xFF17694C.toInt(), 0xFF0B3A2B.toInt(), 0xFF03120D.toInt(), 0xFF3DDC97.toInt()),
            CovelitTheme("classic", "Classic Dark", 0xFF1C1C1E.toInt(), 0xFF0B0B0C.toInt(), 0xFF000000.toInt(), 0xFF0A84FF.toInt()),
        )

        fun of(key: String) = ALL.firstOrNull { it.key == key } ?: ALL[0]
    }

    /** Background gradient (dimmed at the top so text stays readable), and every view tagged "accent" or "accent_text". */
    fun apply(activity: Activity, root: View) {
        activity.window.decorView.background = background()
        tint(root)
    }

    fun background() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(blend(top, bottom, 0.45f), mid, bottom))

    fun tint(root: View) {
        // Warm Copper keeps the original copper drawables (gradient buttons).
        when (root.tag) {
            "accent" -> root.backgroundTintList = if (key == "copper") null else ColorStateList.valueOf(accent)
            "accent_soft" -> root.backgroundTintList = if (key == "copper") null else ColorStateList.valueOf(accentSoft)
            "accent_text" -> (root as? TextView)?.setTextColor(accent)
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) tint(root.getChildAt(i))
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt() shl s
        return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
    }
}
