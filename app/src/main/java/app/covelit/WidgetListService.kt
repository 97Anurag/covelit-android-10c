package app.covelit

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.widget.RemoteViewsService.RemoteViewsFactory

@Suppress("DEPRECATION")
class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val context: Context) : RemoteViewsFactory {
        private var items: List<Todo> = emptyList()

        override fun onCreate() = Unit
        override fun onDestroy() = Unit

        override fun onDataSetChanged() {
            // The same rows the header counted (falls back to the store if the widget hasn't drawn yet).
            items = CovelitWidget.snapshot ?: Todo.sorted(Store(context).todos.filter { !it.completed })
        }

        override fun getCount() = items.size
        override fun getViewTypeCount() = 1
        override fun hasStableIds() = true
        override fun getLoadingView(): RemoteViews? = null
        override fun getItemId(position: Int) = items.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()

        override fun getViewAt(position: Int): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_item)
            val t = items.getOrNull(position) ?: return rv
            rv.setTextViewText(R.id.i_text, t.text)
            val theme = CovelitTheme.of(Store(context).theme)
            rv.setTextColor(R.id.i_text, theme.textColor)
            rv.setInt(R.id.i_check, "setColorFilter", theme.iconColor)
            rv.setImageViewResource(
                R.id.i_prio,
                when (t.priority) {
                    Priority.High -> R.drawable.prio_high
                    Priority.Medium -> R.drawable.prio_medium
                    Priority.Low -> R.drawable.prio_low
                }
            )
            rv.setContentDescription(R.id.i_check, context.getString(R.string.mark_done, t.text))
            rv.setOnClickFillInIntent(R.id.i_row, Intent().putExtra(CovelitWidget.EXTRA_ID, t.id))
            return rv
        }
    }
}
