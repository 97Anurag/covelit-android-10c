package app.covelit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import java.text.DateFormat
import java.util.Date

class CovelitWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { CovelitWidget.update(context, manager, it) }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.w_list) // rows from the same list as the header
        CovelitWidget.autoRefresh(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        CovelitWidget.update(context, manager, id)
        manager.notifyAppWidgetViewDataChanged(intArrayOf(id), R.id.w_list)
    }

    override fun onEnabled(context: Context) = Sync.schedulePeriodic(context)

    override fun onDisabled(context: Context) = Sync.cancelPeriodic(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CovelitWidget.ACTION_REFRESH -> {
                if (Store(context).signedIn) Sync.refreshWidget(context) else CovelitWidget.openApp(context)
            }
            CovelitWidget.ACTION_ITEM -> intent.getStringExtra(CovelitWidget.EXTRA_ID)?.let { Sync.toggle(context, it) }
            else -> super.onReceive(context, intent)
        }
    }
}

object CovelitWidget {
    const val ACTION_REFRESH = "app.covelit.action.REFRESH"
    const val ACTION_ITEM = "app.covelit.action.ITEM"
    const val EXTRA_ID = "id"

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, CovelitWidgetProvider::class.java))
        if (ids.isEmpty()) return
        ids.forEach { update(context, manager, it) }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.w_list)
    }

    /**
     * Refresh when the widget is placed or the launcher redraws it, at most every few minutes.
     * (The limit also avoids a known loop between widgets and background jobs.)
     */
    fun autoRefresh(context: Context) {
        val store = Store(context)
        if (!store.signedIn || store.syncing) return
        val now = System.currentTimeMillis()
        if (now - maxOf(store.lastSynced, store.dashSynced) < 5 * 60_000 || now - store.lastAutoRefresh < 5 * 60_000) return
        store.lastAutoRefresh = now
        Sync.refreshWidget(context)
    }

    fun openApp(context: Context) {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Suppress("DEPRECATION")
    /** The exact open tasks the header and bar were counted from; the list shows these same rows. */
    @Volatile
    var snapshot: List<Todo>? = null

    fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val store = Store(context)
        // One read of the list for the counts, the bar and the rows, so they always match.
        val open = Todo.sorted(store.todos.filter { !it.completed })
        snapshot = open
        val counts = PriorityCounts.of(open)
        val theme = CovelitTheme.of(store.theme)
        val density = context.resources.displayMetrics.density
        val rv = RemoteViews(context.packageName, R.layout.widget_covelit)
        rv.setInt(android.R.id.background, "setBackgroundResource", theme.widgetBackground)
        rv.setTextColor(R.id.w_count, theme.accent)
        rv.setTextColor(R.id.w_event, theme.accent)
        // Text and icons follow the theme: light on the dark themes, dark ink on Light Pink Butterfly
        rv.setTextColor(R.id.w_title, theme.textColor)
        rv.setTextColor(R.id.w_time, theme.faintColor)
        rv.setTextColor(R.id.w_pokes_text, theme.textColor)
        rv.setTextColor(R.id.w_empty, theme.mutedColor)
        rv.setTextColor(R.id.w_add_text, theme.textColor)
        for (icon in intArrayOf(R.id.w_refresh, R.id.w_add_icon, R.id.w_paste, R.id.w_sheet, R.id.w_shelf, R.id.w_mic))
            rv.setInt(icon, "setColorFilter", theme.iconColor)

        // Header: this month's deliverables counter (falls back to tasks left)
        val summary = store.summary
        rv.setTextViewText(
            R.id.w_count,
            when {
                store.syncing -> context.getString(R.string.syncing)
                !store.signedIn -> ""
                summary != null -> "${summary.counter} delivered"
                else -> context.getString(R.string.left_count, counts.total)
            }
        )

        // Next meeting (from Covelit PC) and your availability
        val next = store.nextEvent?.takeIf { it.end > System.currentTimeMillis() }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        rv.setTextViewText(
            R.id.w_event,
            if (next == null) "No meetings coming up" else {
                val now = System.currentTimeMillis()
                val day = when {
                    next.start <= now -> "Now"
                    isToday(next.start) -> time.format(Date(next.start))
                    else -> java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(next.start)) + " " + time.format(Date(next.start))
                }
                "$day · ${next.title}"
            }
        )
        val me = store.teamStatus?.me
        rv.setViewVisibility(R.id.w_avail, if (me == null) android.view.View.GONE else android.view.View.VISIBLE)
        if (me != null) {
            rv.setTextViewText(R.id.w_avail,
                if (me.away) (if (me.coveredByName.isNotBlank()) "Away · ${me.coveredByName}" else "Away") else "Available")
            rv.setTextColor(R.id.w_avail, when {
                theme.isLight -> if (me.away) 0xFFA8530A.toInt() else 0xFF1B7A3A.toInt()
                me.away -> 0xFFFFB86B.toInt()
                else -> context.getColor(R.color.ok)
            })
        }

        // Priority bar, drawn to the widget's current width
        val widthDp = manager.getAppWidgetOptions(widgetId).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            .takeIf { it > 0 } ?: 250
        val barW = ((widthDp - 32) * density).toInt()
        rv.setImageViewBitmap(R.id.w_bar, BarRenderer.bitmap(context, barW, (6 * density).toInt(), counts))

        if (store.lastError.isNotEmpty() && !store.syncing) {
            rv.setTextViewText(R.id.w_label, store.lastError)
            rv.setTextColor(R.id.w_label, if (theme.isLight) 0xFFB3261E.toInt() else context.getColor(R.color.warn))
            rv.setTextViewText(R.id.w_time, "")
        } else {
            rv.setTextViewText(R.id.w_label, counts.label())
            rv.setTextColor(R.id.w_label, theme.mutedColor)
            rv.setTextViewText(R.id.w_time, syncedText(maxOf(store.lastSuccess, store.lastSynced, store.dashSynced)))
        }

        // Pokes for you, stacked with the strongest in front
        val pokes = store.teamStatus?.incoming.orEmpty()
        rv.setViewVisibility(R.id.w_pokes_row, if (pokes.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE)
        if (pokes.isNotEmpty()) {
            val top = PokeStack.sorted(pokes).first()
            val size = (28 * density).toInt()
            rv.setImageViewBitmap(R.id.w_pokes, PokeStack.bitmap(context, pokes, size) { updateAll(context) })
            rv.setTextViewText(R.id.w_pokes_text,
                "${top.otherName.ifBlank { "A teammate" }} poked you · ${TeamStatus.levelName(top.level)}" + if (pokes.size > 1) "  +${pokes.size - 1}" else "")
            rv.setOnClickPendingIntent(R.id.w_pokes_row,
                activity(context, 17, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TEAM)))
        }

        // Task list
        val service = Intent(context, WidgetListService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        rv.setRemoteAdapter(R.id.w_list, service)
        rv.setEmptyView(R.id.w_list, R.id.w_empty)
        rv.setTextViewText(
            R.id.w_empty,
            context.getString(if (store.signedIn) R.string.all_clear else R.string.tap_to_connect)
        )
        val itemTemplate = PendingIntent.getBroadcast(
            context, widgetId,
            Intent(context, CovelitWidgetProvider::class.java).setAction(ACTION_ITEM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        rv.setPendingIntentTemplate(R.id.w_list, itemTemplate)

        // Buttons
        val openApp = activity(context, 10, Intent(context, MainActivity::class.java))
        rv.setOnClickPendingIntent(R.id.w_title, openApp)
        rv.setOnClickPendingIntent(R.id.w_empty, openApp)
        rv.setOnClickPendingIntent(
            R.id.w_refresh,
            PendingIntent.getBroadcast(
                context, 11,
                Intent(context, CovelitWidgetProvider::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        rv.setOnClickPendingIntent(R.id.w_add, activity(context, 12, Intent(context, QuickAddActivity::class.java)))
        rv.setOnClickPendingIntent(R.id.w_paste, activity(context, 13, Intent(context, PasteActivity::class.java)))
        rv.setOnClickPendingIntent(
            R.id.w_shelf,
            activity(context, 15, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_SHELF))
        )
        val sheet = store.sheetUrl
        rv.setOnClickPendingIntent(
            R.id.w_sheet,
            if (sheet.isNotEmpty()) activity(context, 16, Intent(Intent.ACTION_VIEW, Uri.parse(sheet)))
            else activity(context, 16, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CAMPAIGNS))
        )
        rv.setOnClickPendingIntent(
            R.id.w_mic,
            activity(context, 14, Intent(context, QuickAddActivity::class.java).putExtra(QuickAddActivity.EXTRA_VOICE, true))
        )

        manager.updateAppWidget(widgetId, rv)
    }

    /** The real last successful sync: the time today, else the day and time. */
    private fun syncedText(millis: Long): String {
        if (millis <= 0) return ""
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
        return "Synced " + if (isToday(millis)) time else java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(Date(millis)) + " " + time
    }

    private fun isToday(millis: Long): Boolean {
        val a = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        val b = java.util.Calendar.getInstance()
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    }

    private fun activity(context: Context, code: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(
            context, code,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
