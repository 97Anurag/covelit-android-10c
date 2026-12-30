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
 * The 8 Covelit themes, the same on the phone, the widget and the PC (Settings › Theme). [motif] is a faint picture
 * over the gradient (mountains, flowers, a tech grid, a sunrise, grass, butterflies, lightning), kept light so text,
 * badges and the High/Med/Low colours stay readable. Light Pink Butterfly is the light one: everything turns to dark ink.
 */
data class CovelitTheme(
    val key: String, val name: String, val top: Int, val mid: Int, val bottom: Int, val accent: Int,
    val motif: Int = 0, val widgetBackground: Int = R.drawable.widget_bg,
) {
    val accentSoft get() = (accent and 0x00FFFFFF) or 0x33000000

    /** Text on an accent-coloured button: dark on light accents (Yellow Flower, Minimal B&W, Yellow Thunder), else white. */
    val onAccent: Int get() = if (lum(accent) > 0.55) 0xFF141414.toInt() else 0xFFFFFFFF.toInt()

    /** A light background (Light Pink Butterfly): text, icons, cards and the Horus logo turn dark. */
    val isLight: Boolean get() = (lum(top) + lum(mid) + lum(bottom)) / 3 > 0.55

    /** The Horus logo's colour: white on dark themes, near-black on light ones. */
    val logoColor: Int get() = if (isLight) INK else 0xF2FFFFFF.toInt()

    /** Main text, secondary text and icons on this theme (used by the widget, which can't be walked like a screen). */
    val textColor: Int get() = if (isLight) INK else 0xFFFFF3E6.toInt()
    val mutedColor: Int get() = if (isLight) INK_MUTED else 0xFFB9A193.toInt()
    val faintColor: Int get() = if (isLight) INK_FAINT else 0xFF8A7466.toInt()
    val iconColor: Int get() = if (isLight) INK_ICON else 0xFFE8D3C4.toInt()

    companion object {
        const val INK = 0xFF1C1218.toInt()
        const val INK_MUTED = 0xFF5E4753.toInt()
        const val INK_FAINT = 0xFF7D6571.toInt()
        const val INK_ICON = 0xFF2A1D24.toInt()

        /** The 8 themes, the same on the PC, here and on the widget. */
        val ALL = listOf(
            CovelitTheme("blue_mountains", "Blue Mountains", 0xFF3A73C4.toInt(), 0xFF1B3F7A.toInt(), 0xFF0B1C3C.toInt(), 0xFF8CC4FF.toInt(),
                R.drawable.motif_mountains, R.drawable.widget_bg_blue_mountains),
            CovelitTheme("yellow_flower", "Yellow Flower", 0xFF6B4E0A.toInt(), 0xFF3D2C06.toInt(), 0xFF1A1203.toInt(), 0xFFFFCC33.toInt(),
                R.drawable.motif_flowers, R.drawable.widget_bg_yellow_flower),
            CovelitTheme("techie", "Techie", 0xFF0B1A2A.toInt(), 0xFF071220.toInt(), 0xFF020509.toInt(), 0xFF00E5FF.toInt(),
                R.drawable.motif_tech, R.drawable.widget_bg_techie),
            CovelitTheme("minimal_bw", "Minimal B&W", 0xFF1A1A1A.toInt(), 0xFF0C0C0C.toInt(), 0xFF000000.toInt(), 0xFFF2F2F2.toInt(),
                0, R.drawable.widget_bg_minimal_bw),
            CovelitTheme("red_sunrise", "Red Sunrise", 0xFFB8401E.toInt(), 0xFF5A1016.toInt(), 0xFF1E0508.toInt(), 0xFFFF8A5C.toInt(),
                R.drawable.motif_sunrise, R.drawable.widget_bg_red_sunrise),
            CovelitTheme("green_grass", "Green Grass & Nature", 0xFF2E7A3A.toInt(), 0xFF0D3A1C.toInt(), 0xFF041208.toInt(), 0xFF8BE38F.toInt(),
                R.drawable.motif_grass, R.drawable.widget_bg_green_grass),
            CovelitTheme("pink_butterfly", "Light Pink Butterfly", 0xFFF4C2D6.toInt(), 0xFFFBDCE7.toInt(), 0xFFFFF3F7.toInt(), 0xFFC2185B.toInt(),
                R.drawable.motif_butterfly, R.drawable.widget_bg_pink_butterfly),
            CovelitTheme("yellow_thunder", "Yellow Thunder", 0xFF2B2A1A.toInt(), 0xFF1A1A24.toInt(), 0xFF0A0A0F.toInt(), 0xFFFFE600.toInt(),
                R.drawable.motif_thunder, R.drawable.widget_bg_yellow_thunder),
        )

        /** Older theme names (before Phase 12) move to the closest of the 8. */
        private val RENAMED = mapOf("copper" to "red_sunrise", "sunset" to "red_sunrise", "midnight" to "blue_mountains",
            "emerald" to "green_grass", "classic" to "minimal_bw")

        const val DEFAULT = "red_sunrise"

        fun of(key: String) = ALL.firstOrNull { it.key == (RENAMED[key] ?: key) } ?: ALL.first { it.key == DEFAULT }

        /** Each motif is read once (they are large). */
        private val motifs = HashMap<Int, android.graphics.Bitmap>()

        private fun lum(c: Int) = (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)) / 255

        // The layouts are drawn in light-on-dark colours. On a light theme each of them swaps for its dark ink.
        private val TO_LIGHT = mapOf(
            0xFFFFF3E6.toInt() to INK, 0xFFFFFFFF.toInt() to INK, 0xFFB9A193.toInt() to INK_MUTED, 0xFF8A7466.toInt() to INK_FAINT,
            0xFFE8D3C4.toInt() to INK_ICON, 0xFFC9AE9C.toInt() to INK_MUTED, 0xFFFFB4A8.toInt() to 0xFFB3261E.toInt(),
            0xFF8EE6A5.toInt() to 0xFF1B7A3A.toInt(), 0xFFE3A774.toInt() to 0xFF9C2B5E.toInt(),
        )
        private val TO_DARK = mapOf(
            INK to 0xFFFFF3E6.toInt(), INK_MUTED to 0xFFB9A193.toInt(), INK_FAINT to 0xFF8A7466.toInt(), INK_ICON to 0xFFE8D3C4.toInt(),
            0xFFB3261E.toInt() to 0xFFFFB4A8.toInt(), 0xFF1B7A3A.toInt() to 0xFF8EE6A5.toInt(), 0xFF9C2B5E.toInt() to 0xFFE3A774.toInt(),
        )
        private const val LIGHT_CARD = 0xD9FFFFFF.toInt()
    }

    /** Background gradient with the motif, light or dark ink for the text, and every view tagged "accent" or "accent_text". */
    fun apply(activity: Activity, root: View) {
        activity.window.decorView.background = background(activity)
        // Dark status-bar icons on a light theme
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val bars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(if (isLight) bars else 0, bars)
        }
        tint(root)
    }

    fun background(context: Context): Drawable {
        val gradient = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if (isLight) intArrayOf(bottom, mid, top) else intArrayOf(blend(top, bottom, 0.45f), mid, bottom))
        if (motif == 0) return gradient
        val bitmap = motifs.getOrPut(motif) { android.graphics.BitmapFactory.decodeResource(context.resources, motif) }
        val picture = BitmapDrawable(context.resources, bitmap).apply { gravity = Gravity.FILL }
        return LayerDrawable(arrayOf(gradient, picture))
    }

    /**
     * Colours one screen (call it again after rows are added; it only changes what needs to change). On a light theme
     * text, hints and icons switch to dark ink and cards turn white, so nothing light sits on the light background.
     */
    fun tint(root: View) {
        val swap = if (isLight) TO_LIGHT else TO_DARK
        if (root is TextView && root.tag != "accent") {
            val c = root.currentTextColor
            swap[c]?.let { root.setTextColor(it) }
            swap[root.currentHintTextColor]?.let { root.setHintTextColor(it) }
            root.compoundDrawableTintList?.defaultColor?.let { d -> swap[d]?.let { root.compoundDrawableTintList = ColorStateList.valueOf(it) } }
        }
        if (root is ImageView && root.tag != "horus_logo") {
            root.imageTintList?.defaultColor?.let { d -> swap[d]?.let { root.imageTintList = ColorStateList.valueOf(it) } }
        }
        val card = root.getTag(R.id.tag_card) as? Boolean ?: isCard(root).also { root.setTag(R.id.tag_card, it) }
        if (card) root.backgroundTintList = if (isLight) ColorStateList.valueOf(LIGHT_CARD) else null
        when (root.tag) {
            "accent" -> {
                root.backgroundTintList = ColorStateList.valueOf(accent)
                (root as? TextView)?.setTextColor(onAccent)
            }
            "accent_soft" -> root.backgroundTintList = ColorStateList.valueOf(accentSoft)
            "accent_text" -> (root as? TextView)?.setTextColor(if (isLight) darken(accent) else accent)
            "horus_logo" -> (root as? ImageView)?.imageTintList = ColorStateList.valueOf(logoColor)
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) tint(root.getChildAt(i))
    }

    private fun isCard(v: View): Boolean {
        val bg = v.background?.constantState ?: return false
        return bg == v.context.getDrawable(R.drawable.card_bg)?.constantState
    }

    private fun darken(c: Int): Int = if (lum(c) > 0.45) blend(c, 0xFF000000.toInt(), 0.45f) else c

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt() shl s
        return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
    }
}
