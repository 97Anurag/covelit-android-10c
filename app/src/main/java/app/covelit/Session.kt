package app.covelit

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

/** Sign-in state: saving a login, push registration, and signing out (with the DEACTIVATED wipe). */
object Session {
    /** Saves a sign-in (email + PIN + Phone Code). Personal sync is on from here: nothing else to set up. */
    fun applyLogin(context: Context, json: JSONObject, email: String) {
        val store = Store(context)
        val newId = json.optJSONObject("employee")?.optString("employeeId").orEmpty()
        // Someone else signed in on this phone: nothing of the last person's stays, not even changes still waiting to sync.
        store.employee?.takeIf { it.employeeId != newId }?.let { clearPerson(context, store) }
        store.token = json.optString("token")
        json.optJSONObject("employee")?.let { store.employeeJson = it.toString() }
        json.optJSONObject("config")?.let { store.configJson = it.toString() }
        store.lastEmail = email
        store.fcmSent = ""
        Sync.refreshAll(context)
        Sync.schedulePeriodic(context)
        registerPush(context)
        CovelitWidget.updateAll(context)
    }

    /**
     * Everything of the person who was signed in: To-Do, Clips, Shelf, Links, waiting changes and sync jobs, cached
     * team data, pictures, downloaded and queued files, and notifications. Used on sign-out and when someone else signs in.
     */
    private fun clearPerson(context: Context, store: Store) {
        Sync.cancelAll(context)
        store.wipe()
        Avatars.clearAll(context)
        File(context.filesDir, "shelf-upload").deleteRecursively()
        File(context.cacheDir, "shelf").deleteRecursively()
        Notifications.cancelAll(context)
    }

    /** Sends this phone's push token after sign-in or when Firebase gives a new one. Quietly does nothing without Firebase. */
    fun registerPush(context: Context) {
        val store = Store(context)
        if (!store.signedIn) return
        if (store.fcmToken.isNotBlank() && store.fcmToken != store.fcmSent) Sync.registerPush(context, store.fcmToken)
        Push.fetchToken(context) { token ->
            val s = Store(context)
            s.fcmToken = token
            if (s.signedIn && token != s.fcmSent) Sync.registerPush(context, token)
        }
    }

    /**
     * [wipe] = DEACTIVATED or you signed out: remove the session, cached campaign and team data, personal sync
     * credentials, cached pictures and anything still queued. Otherwise (session ended) only the token goes.
     */
    fun signOut(context: Context, wipe: Boolean, message: String, @Suppress("UNUSED_PARAMETER") deactivated: Boolean = wipe) {
        val app = context.applicationContext
        val store = Store(app)
        if (wipe) {
            clearPerson(app, store)
            Push.deleteToken(app)
        } else {
            store.token = ""
        }
        CovelitWidget.updateAll(app)
        val intent = Intent(app, LoginActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LoginActivity.EXTRA_MESSAGE, message)
        try { app.startActivity(intent) } catch (_: Exception) { } // background start may be blocked; the app opens on sign-in anyway
    }
}
