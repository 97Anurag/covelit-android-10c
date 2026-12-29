package app.covelit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Poke alerts on three channels: Low = silent in the shade, Mid = normal sound and vibration, High = heads-up.
 * When you are Away, Mid and High arrive silently too (the quiet rule).
 */
object Notifications {
    const val LOW = "poke_low"
    const val MID = "poke_mid"
    const val HIGH = "poke_high"
    private const val TAG = "poke"
    private const val GROUP = "covelit-pokes"
    private const val SUMMARY_ID = 0x0C0E1

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(LOW, "Pokes: Low (silent)", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Low pokes, and every poke while you are Away. Shows in the shade without a sound."
            setSound(null, null)
            enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(MID, "Pokes: Mid", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Mid pokes, with the normal sound and vibration."
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(HIGH, "Pokes: High (pop-up)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "High pokes pop up on screen."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
        })
    }

    fun channelFor(level: Int, away: Boolean) = when {
        level <= 1 || away -> LOW
        level == 2 -> MID
        else -> HIGH
    }

    /** Runs on Firebase's background thread, so the sender's picture can be fetched here (a few seconds at most). */
    fun showPoke(context: Context, fromId: String, fromName: String, dpUrl: String, level: Int, away: Boolean) {
        createChannels(context)
        val name = fromName.ifBlank { "A teammate" }
        val size = (64 * context.resources.displayMetrics.density).toInt()
        val face = Avatars.loadBlocking(context, fromId, dpUrl, size) ?: Avatars.initialsBitmap(name, size, TeamStatus.levelColor(level))
        val open = PendingIntent.getActivity(
            context, fromId.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TEAM)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val clear = PendingIntent.getBroadcast(
            context, fromId.hashCode() + 1,
            Intent(context, PokeActionReceiver::class.java).setAction(PokeActionReceiver.ACTION_CLEAR).putExtra(PokeActionReceiver.EXTRA_FROM, fromId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val levelText = when (level) { 1 -> "Low"; 2 -> "Mid"; else -> "High" }
        val n = NotificationCompat.Builder(context, channelFor(level, away))
            .setSmallIcon(R.drawable.ic_stat_covelit)
            .setLargeIcon(face)
            .setColor(TeamStatus.levelColor(level))
            .setContentTitle("$name poked you")
            .setContentText("$levelText priority" + if (away && level >= 2) " · arrived quietly because you're Away" else "")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (level >= 3 && !away) NotificationCompat.PRIORITY_HIGH else if (level == 2 && !away) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .setSilent(level <= 1 || away)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Clear", clear)
            .setGroup(GROUP) // pokes from different people stay side by side
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .build()
        try {
            val nm = NotificationManagerCompat.from(context)
            nm.notify(TAG, fromId.hashCode(), n)
            // A quiet summary keeps the earlier pokes listed under the new one.
            nm.notify(TAG, SUMMARY_ID, NotificationCompat.Builder(context, LOW)
                .setSmallIcon(R.drawable.ic_stat_covelit).setColor(TeamStatus.levelColor(level))
                .setContentTitle("Pokes for you").setGroup(GROUP).setGroupSummary(true).setSilent(true).setAutoCancel(true)
                .setContentIntent(open).build())
        } catch (_: SecurityException) { }
    }

    fun cancelPoke(context: Context, fromId: String) = NotificationManagerCompat.from(context).cancel(TAG, fromId.hashCode())

    fun cancelAll(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** The Clear button on a poke notification. */
class PokeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CLEAR) return
        val from = intent.getStringExtra(EXTRA_FROM) ?: return
        if (!Store(context).signedIn) return
        val pokeId = Store(context).teamStatus?.incomingFrom(from)?.pokeId.orEmpty()
        Sync.clearPoke(context, pokeId, from)
    }

    companion object {
        const val ACTION_CLEAR = "app.covelit.CLEAR_POKE"
        const val EXTRA_FROM = "from"
    }
}
