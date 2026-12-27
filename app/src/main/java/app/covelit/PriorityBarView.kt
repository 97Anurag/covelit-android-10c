package app.covelit

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View

class PriorityBarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var counts = PriorityCounts(0, 0, 0)
        set(value) {
            field = value
            contentDescription = value.label()
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        BarRenderer.draw(canvas, width.toFloat(), height.toFloat(), counts, resources.displayMetrics.density)
    }
}
