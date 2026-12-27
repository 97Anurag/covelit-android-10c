package app.covelit

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

/** Sign-in state: saving a login, push registration, and signing out (with the DEACTIVATED wipe). */
object Session {
    fun applyLogin(context: Context, json: JSONObject, email: String) {
        val store = Store(context)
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
    fun signOut(context: Context, wipe: Boolean, message: String) {
        val app = context.applicationContext
        val store = Store(app)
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
