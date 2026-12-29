package app.covelit

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Firebase is optional: a build without app/google-services.json has no FirebaseApp, and push simply stays off. */
object Push {
    fun available(context: Context): Boolean = try {
        FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
    } catch (e: Exception) {
        false
    }

    fun fetchToken(context: Context, done: (String) -> Unit) {
        if (!available(context)) return
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { t -> if (!t.isNullOrBlank()) done(t) }
        } catch (_: Exception) { }
    }

    fun deleteToken(context: Context) {
        if (!available(context)) return
        try { FirebaseMessaging.getInstance().deleteToken() } catch (_: Exception) { }
    }
}

/** Receives poke data messages from the Covelit script (FCM HTTP v1). */
class CovelitMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val store = Store(this)
        store.fcmToken = token
        if (store.signedIn) Sync.registerPush(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val store = Store(this)
        if (!store.signedIn) return
        // A teammate changed Available / Away: refresh the team at once (no notification).
        if (data["type"] == "status") { Sync.refreshTeam(this); return }
        if (data["type"] != "poke") return
        val from = data["fromEmployeeId"].orEmpty()
        val level = data["level"]?.toIntOrNull() ?: 0
        if (from.isBlank()) return
        if (level <= 0) Notifications.cancelPoke(this, from)
        else Notifications.showPoke(this, from, data["fromName"].orEmpty(), data["fromDpUrl"].orEmpty(), level, data["recipientStatus"] == "Away")
        Sync.refreshTeam(this)
    }
}
