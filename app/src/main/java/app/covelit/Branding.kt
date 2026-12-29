package app.covelit

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView

/**
 * The Horus Media logo spots (tag "horus_logo"): the sign-in cover, the menu's team cover, the footers and the
 * Android 12+ splash. Until the real logo file is dropped in (drawable-nodpi/horus_logo.png and horus_brand.png),
 * the placeholder is 1 x 1 and the spots simply hide, so the text still reads "powered by Horus Media".
 */
object Branding {
    fun hideMissing(root: View) {
        if (root is ImageView && root.tag == "horus_logo") {
            val d = root.drawable
            if (d == null || d.intrinsicWidth in 0..7) root.visibility = View.GONE
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) hideMissing(root.getChildAt(i))
    }
}
