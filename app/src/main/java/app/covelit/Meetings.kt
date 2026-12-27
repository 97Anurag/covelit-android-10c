package app.covelit

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract

/** Today's and tomorrow's meetings from the phone's own calendars (Google Calendar syncs here), with a Join link when there is one. */
data class Meeting(val title: String, val start: Long, val end: Long, val allDay: Boolean, val where: String, val joinUrl: String?)

object Meetings {
    private val JOIN = Regex("https://(meet\\.google\\.com/[a-z0-9-]+|[\\w.-]*zoom\\.us/j/[^\\s\"<>]+|teams\\.microsoft\\.com/l/meetup-join/[^\\s\"<>]+|teams\\.live\\.com/meet/[^\\s\"<>]+)", RegexOption.IGNORE_CASE)

    fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun upcoming(context: Context, limit: Int = 4): List<Meeting> {
        if (!allowed(context)) return emptyList()
        val now = System.currentTimeMillis()
        val until = java.time.LocalDate.now().plusDays(2).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, now - 6 * 3600_000L)
            android.content.ContentUris.appendId(it, until)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val out = mutableListOf<Meeting>()
        try {
            context.contentResolver.query(uri, cols, "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    val end = c.getLong(2)
                    if (end <= now) continue
                    if (c.getInt(6) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val where = c.getString(4).orEmpty()
                    val join = JOIN.find(where + " " + c.getString(5).orEmpty())?.value
                    out += Meeting(c.getString(0).orEmpty().ifBlank { "(No title)" }, c.getLong(1), end, c.getInt(3) == 1, where, join)
                }
            }
        } catch (_: Exception) {
        }
        // Timed meetings first; all-day items only if nothing else.
        val timed = out.filter { !it.allDay }
        return (timed.ifEmpty { out }).take(limit)
    }
}
