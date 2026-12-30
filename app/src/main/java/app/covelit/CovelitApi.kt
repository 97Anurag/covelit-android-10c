package app.covelit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Something the user can fix, such as a wrong secret. Retrying won't help. [code] is the script's error code. */
open class CovelitException(message: String, val code: String = "") : Exception(message)

/** The admin turned this account off (or the session ended): wipe this phone's copy and go back to sign-in. */
class SignedOutException(message: String, code: String, val wipe: Boolean) : CovelitException(message, code)

/**
 * Talks to the user's own Covelit Sync script (Google Apps Script web app).
 * Actions: list, add, toggle, cycle, delete, inbox, clip,
 * clips_list, clip_add, clip_pin, clip_delete, shelf_list, shelf_upload, shelf_download, shelf_delete.
 * Phase 10C: [login] gives a session token, and [session] sends team and campaign actions with it.
 */
object CovelitApi {
    private const val TIMEOUT_MS = 25_000

    fun checkUrl(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return "Paste your Web app URL first"
        if (!u.startsWith("https://script.google.com/")) return "The link should start with https://script.google.com/"
        if (!u.substringBefore('?').endsWith("/exec")) return "Use the Web app URL that ends with /exec"
        return null
    }

    /** Team actions. Everything else is personal (your own folder), with the same token since Phase 12. */
    val SESSION_ACTIONS = setOf(
        "authMe", "getTeamStatus", "setAvailability", "setPoke", "clearPoke", "registerFcmToken", "uploadProfilePhoto",
        "campaigns_list", "campaign_upsert", "campaign_delete", "invoice_upload",
    )

    /**
     * Phase 12: your own To-Do, Clips, Shelf and Links, in your own folder kept by the Covelit script, with the same
     * session token (signed in with your Phone Code). [json] sends the fields as JSON (used for file uploads).
     */
    suspend fun personal(
        store: Store,
        action: String,
        params: Map<String, String> = emptyMap(),
        json: Boolean = false,
        timeoutMs: Int = TIMEOUT_MS,
    ): JSONObject = session(store.teamUrl, store.token, action, params, json, timeoutMs)

    /** Email + 6-digit PIN + the Phone Code from Covelit on the PC. Answers token, expiresAt, employee and config. */
    suspend fun login(url: String, email: String, pin: String, phoneCode: String): JSONObject {
        if (url.isBlank()) throw CovelitException("Covelit isn't set up in this app yet. Ask your admin")
        return post(url, linkedMapOf("action" to "authLogin"),
            mapOf("email" to email.trim(), "pin" to pin.trim(), "client" to "phone", "phoneCode" to phoneCode.trim()), false, TIMEOUT_MS)
    }

    /** A team action with your session token. */
    suspend fun session(
        url: String,
        token: String,
        action: String,
        params: Map<String, String> = emptyMap(),
        json: Boolean = false,
        timeoutMs: Int = TIMEOUT_MS,
    ): JSONObject {
        if (token.isBlank()) throw SignedOutException("Sign in again", "AUTH_REQUIRED", wipe = false)
        return post(url, linkedMapOf("token" to token, "action" to action), params, json, timeoutMs)
    }

    private suspend fun post(
        url: String,
        auth: LinkedHashMap<String, String>,
        params: Map<String, String>,
        json: Boolean,
        timeoutMs: Int,
    ): JSONObject =
        withContext(Dispatchers.IO) {
            checkUrl(url)?.let { throw CovelitException(it) }

            val fields = LinkedHashMap<String, String>(auth)
            fields["device"] = "Android"
            fields.putAll(params)
            val body = if (json) {
                JSONObject(fields as Map<*, *>).toString().toByteArray(Charsets.UTF_8)
            } else {
                fields.entries.joinToString("&") {
                    URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
                }.toByteArray(Charsets.UTF_8)
            }

            var conn = (URL(url.trim()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = timeoutMs
                doOutput = true
                setFixedLengthStreamingMode(body.size)
                setRequestProperty(
                    "Content-Type",
                    if (json) "application/json; charset=utf-8" else "application/x-www-form-urlencoded; charset=utf-8"
                )
            }
            conn.outputStream.use { it.write(body) }

            // Google answers a POST with a redirect to the result, which is fetched with GET.
            var code = conn.responseCode
            var hops = 0
            while (code in 300..399 && hops < 5) {
                val location = conn.getHeaderField("Location") ?: break
                val next = URL(conn.url, location)
                conn.disconnect()
                if (next.protocol != "https") throw IOException("Unsafe redirect")
                conn = (next.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = TIMEOUT_MS
                    readTimeout = timeoutMs
                }
                code = conn.responseCode
                hops++
            }

            val text = try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
            } finally {
                conn.disconnect()
            }

            when {
                code == 404 -> throw CovelitException("Google can't find this script. Check the Web app URL")
                code in 500..599 -> throw IOException("Google had a problem ($code)")
                code !in 200..299 -> throw CovelitException("Google answered $code. Check the Web app URL")
            }
            val trimmed = text.trimStart()
            if (!trimmed.startsWith("{")) {
                throw CovelitException("Google sent a sign-in page. In your deployment, set Who has access to Anyone")
            }
            val json = JSONObject(trimmed)
            if (!json.optBoolean("ok")) {
                val code = json.optString("error")
                val message = json.optString("message").ifBlank { code }.ifBlank { "The script said no" }
                when {
                    code == "DEACTIVATED" || json.optBoolean("wipeLocal") ->
                        throw SignedOutException(message.takeIf { it != code } ?: "Your Covelit access was turned off by your admin", code, wipe = true)
                    code == "AUTH_REQUIRED" -> throw SignedOutException(message.takeIf { it != code } ?: "Your sign-in ended. Sign in again", code, wipe = false)
                    // A sign-in from before Phase 12 (no Phone Code): sign in again to turn on To-Do, Clips and Shelf sync
                    code == "PHONE_CODE_NEEDED" -> throw SignedOutException(message.takeIf { it != code } ?: "Sign in again with your Phone Code from Covelit on your PC", code, wipe = false)
                    code == "PHONE_CODE_MISSING" -> throw CovelitException(message.takeIf { it != code } ?: "Type the Phone Code from Covelit on your PC (Settings, Your phone)", code)
                    code == "PHONE_CODE_WRONG" -> throw CovelitException(message.takeIf { it != code } ?: "That Phone Code doesn't match. Copy it again from Covelit on your PC", code)
                    code == "WRONG_LOGIN" -> throw CovelitException(message.takeIf { it != code } ?: "That email or PIN didn't match", code)
                    code == "TOO_MANY_ATTEMPTS" -> throw CovelitException(message.takeIf { it != code } ?: "Too many tries. Wait 15 minutes, then try again", code)
                    code == "BUSY" -> throw IOException(message) // the Sheet was busy: retry
                    else -> throw CovelitException(message, code)
                }
            }
            json
        }
}
