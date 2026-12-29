package app.covelit

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

/** Sign-in state: saving a login, push registration, and signing out (with the DEACTIVATED wipe). */
object Session {
    /** [personalUrl]/[personalSecret]: typed on the sign-in screen (empty = keep or restore this person's saved ones). */
    fun applyLogin(context: Context, json: JSONObject, email: String, personalUrl: String = "", personalSecret: String = "") {
        val store = Store(context)
        val newId = json.optJSONObject("employee")?.optString("employeeId").orEmpty()
        // Someone else signed in on this phone: nothing of the last person's stays (their sync settings are kept for them).
        store.employee?.takeIf { it.employeeId != newId }?.let { prev ->
            store.keepPersonalFor(prev.employeeId)
            Sync.cancelAll(context)
            store.wipe()
            Avatars.clearAll(context)
            Notifications.cancelAll(context)
        }
        if (personalSecret.isNotBlank()) {
            store.url = personalUrl
            store.secret = personalSecret
        } else if (!store.isConfigured && newId.isNotBlank()) {
            store.restorePersonalFor(newId)
        }
        if (newId.isNotBlank()) store.keepPersonalFor(newId)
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
    fun signOut(context: Context, wipe: Boolean, message: String, deactivated: Boolean = wipe) {
        val app = context.applicationContext
        val store = Store(app)
        store.employee?.let { me -> if (deactivated) store.forgetPersonalFor(me.employeeId) else store.keepPersonalFor(me.employeeId) }
        if (wipe) {
            Sync.cancelAll(app)
            store.wipe()
            Avatars.clearAll(app)
            File(app.filesDir, "shelf-upload").deleteRecursively()
            Push.deleteToken(app)
            Notifications.cancelAll(app)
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
