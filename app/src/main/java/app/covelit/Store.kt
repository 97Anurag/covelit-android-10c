package app.covelit

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Settings and the last synced list, kept on this phone only. */
class Store(context: Context) {
    internal val rawPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("covelit", Context.MODE_PRIVATE)

    var url: String
        get() = rawPrefs.getString("url", "") ?: ""
        set(v) = rawPrefs.edit().putString("url", v.trim()).apply()

    var secret: String
        get() = rawPrefs.getString("secret", "") ?: ""
        set(v) = rawPrefs.edit().putString("secret", v.trim()).apply()

    /** Personal sync (your own Covelit Sync script + secret) is set up. To-Do, Clips and Links also work without it, on this phone only. */
    val isConfigured get() = secret.isNotBlank() && personalUrl.isNotBlank()

    /** Your own Web app URL, or (left empty) the Team Web app URL: the admin's owner secret works with it too. */
    val personalUrl get() = url.ifBlank { teamUrl }

    // ---------- Phase 10C: team sign-in ----------

    /** Admin override for the team Web app URL. Empty = the URL built into this app. */
    var teamUrlOverride: String
        get() = rawPrefs.getString("teamUrlOverride", "") ?: ""
        set(v) = rawPrefs.edit().putString("teamUrlOverride", v.trim()).apply()

    val teamUrl get() = teamUrlOverride.ifBlank { BuildConfig.TEAM_SCRIPT_URL }

    /** Session token, encrypted with a key that never leaves this phone's keystore. */
    var token: String
        get() = Crypto.decrypt(rawPrefs.getString("token", "") ?: "")
        set(v) = rawPrefs.edit().putString("token", if (v.isBlank()) "" else Crypto.encrypt(v)).apply()

    var employeeJson: String
        get() = rawPrefs.getString("employee", "") ?: ""
        set(v) = rawPrefs.edit().putString("employee", v).apply()

    val employee: Employee?
        get() = employeeJson.takeIf { it.isNotBlank() }?.let { try { Employee.fromJson(JSONObject(it)) } catch (e: Exception) { null } }

    val signedIn get() = token.isNotBlank() && employee != null

    var configJson: String
        get() = rawPrefs.getString("config", "") ?: ""
        set(v) = rawPrefs.edit().putString("config", v).apply()

    val config: AppConfig get() = AppConfig.fromJson(configJson)

    var lastEmail: String
        get() = rawPrefs.getString("lastEmail", "") ?: ""
        set(v) = rawPrefs.edit().putString("lastEmail", v.trim()).apply()

    /** The Android version whose update banner was closed. */
    var dismissedUpdate: String
        get() = rawPrefs.getString("dismissedUpdate", "") ?: ""
        set(v) = rawPrefs.edit().putString("dismissedUpdate", v).apply()

    /** The last getTeamStatus answer, as JSON. */
    var teamStatusJson: String
        get() = rawPrefs.getString("teamStatus", "") ?: ""
        set(v) = rawPrefs.edit().putString("teamStatus", v).apply()

    val teamStatus: TeamStatus?
        get() = teamStatusJson.takeIf { it.isNotBlank() }?.let { try { TeamStatus(JSONObject(it)) } catch (e: Exception) { null } }

    var teamError: String
        get() = rawPrefs.getString("teamError", "") ?: ""
        set(v) = rawPrefs.edit().putString("teamError", v).apply()

    /** This phone's push token, and the one last sent to the script. */
    var fcmToken: String
        get() = rawPrefs.getString("fcmToken", "") ?: ""
        set(v) = rawPrefs.edit().putString("fcmToken", v).apply()

    var fcmSent: String
        get() = rawPrefs.getString("fcmSent", "") ?: ""
        set(v) = rawPrefs.edit().putString("fcmSent", v).apply()

    /** copper, midnight, sunset, emerald or classic (the same themes as Covelit PC). */
    var theme: String
        get() = rawPrefs.getString("theme", "copper") ?: "copper"
        set(v) = rawPrefs.edit().putString("theme", v).apply()

    var askedNotifications: Boolean
        get() = rawPrefs.getBoolean("askedNotifications", false)
        set(v) = rawPrefs.edit().putBoolean("askedNotifications", v).apply()

    // ---------- Personal sync settings kept per person (encrypted), so the same person gets them back ----------

    private val vault: SharedPreferences = context.applicationContext.getSharedPreferences("covelit_vault", Context.MODE_PRIVATE)

    private fun vaultKey(employeeId: String) = "p_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest(employeeId.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    /** Saves this phone's personal sync URL and secret for [employeeId] (nothing to save = forget it). */
    fun keepPersonalFor(employeeId: String) {
        if (employeeId.isBlank()) return
        if (secret.isBlank()) { vault.edit().remove(vaultKey(employeeId)).apply(); return }
        val json = JSONObject().put("url", url).put("secret", secret).toString()
        vault.edit().putString(vaultKey(employeeId), Crypto.encrypt(json, Crypto.VAULT)).apply()
    }

    /** Puts back the personal sync settings this person used on this phone before. true = found. */
    fun restorePersonalFor(employeeId: String): Boolean {
        val stored = vault.getString(vaultKey(employeeId), "") ?: ""
        val o = try { JSONObject(Crypto.decrypt(stored, Crypto.VAULT)) } catch (e: Exception) { return false }
        val s = o.optString("secret")
        if (s.isBlank()) return false
        url = o.optString("url")
        secret = s
        return true
    }

    fun forgetPersonalFor(employeeId: String) = vault.edit().remove(vaultKey(employeeId)).apply()

    /** Signs out or reacts to DEACTIVATED: removes the session, cached team and campaign data, and sync credentials. */
    fun wipe() {
        val keepUrl = teamUrlOverride
        val keepTheme = theme
        val keepEmail = lastEmail
        rawPrefs.edit().clear().commit()
        rawPrefs.edit().putString("teamUrlOverride", keepUrl).putString("theme", keepTheme).putString("lastEmail", keepEmail).commit()
        Crypto.forget()
    }

    var todos: List<Todo>
        get() = try {
            Todo.listFrom(JSONArray(rawPrefs.getString("todos", "[]")))
        } catch (e: Exception) {
            emptyList()
        }
        set(list) {
            val arr = JSONArray()
            Todo.sorted(list).forEach { arr.put(it.toJson()) }
            rawPrefs.edit().putString("todos", arr.toString()).apply()
        }

    /** To-Do changes still on their way to Google (see TodoOps). */
    var todoOps: List<TodoOp>
        get() = TodoOp.listFrom(rawPrefs.getString("todoOps", "[]") ?: "[]")
        set(v) = rawPrefs.edit().putString("todoOps", TodoOp.toArray(v).toString()).commit().let { }

    /** The last list from Google, before waiting changes are applied. */
    var todosServerJson: String
        get() = rawPrefs.getString("todosServer", "") ?: ""
        set(v) = rawPrefs.edit().putString("todosServer", v).apply()

    /** When a batch of your To-Do changes was last saved by Google. A list fetched before that is older: ignored. */
    var lastTodoWrite: Long
        get() = rawPrefs.getLong("lastTodoWrite", 0)
        set(v) = rawPrefs.edit().putLong("lastTodoWrite", v).apply()

    /** When anything (To-Do, team, campaigns) last came back from Google without a problem. */
    var lastSuccess: Long
        get() = rawPrefs.getLong("lastSuccess", 0)
        set(v) = rawPrefs.edit().putLong("lastSuccess", v).apply()

    /** When the list last came back from Google, in milliseconds. 0 = never. */
    var lastSynced: Long
        get() = rawPrefs.getLong("lastSynced", 0)
        set(v) = rawPrefs.edit().putLong("lastSynced", v).apply()

    /** Last problem talking to Google, shown on the widget. Empty = none. */
    var lastError: String
        get() = rawPrefs.getString("lastError", "") ?: ""
        set(v) = rawPrefs.edit().putString("lastError", v).apply()

    var lastAutoRefresh: Long
        get() = rawPrefs.getLong("lastAutoRefresh", 0)
        set(v) = rawPrefs.edit().putLong("lastAutoRefresh", v).apply()

    var syncing: Boolean
        get() = rawPrefs.getBoolean("syncing", false)
        set(v) = rawPrefs.edit().putBoolean("syncing", v).apply()

    var lastPriority: Priority
        get() = Priority.from(rawPrefs.getString("lastPriority", "Medium"))
        set(v) = rawPrefs.edit().putString("lastPriority", v.label).apply()

    var clips: List<Clip>
        get() = try {
            Clip.listFrom(JSONArray(rawPrefs.getString("clips", "[]")))
        } catch (e: Exception) {
            emptyList()
        }
        set(list) = rawPrefs.edit().putString("clips", Clip.toArray(Clip.sorted(list)).toString()).apply()

    var shelf: List<ShelfFile>
        get() = try {
            ShelfFile.listFrom(JSONArray(rawPrefs.getString("shelf", "[]")))
        } catch (e: Exception) {
            emptyList()
        }
        set(list) = rawPrefs.edit().putString("shelf", ShelfFile.toArray(list.sortedByDescending { it.createdAt }).toString()).apply()

    /** Files on their way up to the Shelf, by name. */
    var uploading: Set<String>
        get() = rawPrefs.getStringSet("uploading", emptySet()) ?: emptySet()
        set(v) = rawPrefs.edit().putStringSet("uploading", v).apply()

    // ---------- Phase 9: Campaigns, Links, Team Availability, widget dashboard ----------

    /** The last campaigns_list answer, as JSON. */
    var campaignsJson: String
        get() = rawPrefs.getString("campaigns", "") ?: ""
        set(v) = rawPrefs.edit().putString("campaigns", v).apply()

    val campaignData: CampaignData?
        get() = campaignsJson.takeIf { it.isNotBlank() }?.let { try { CampaignData(JSONObject(it)) } catch (e: Exception) { null } }

    /** Counter and incentive (from campaigns_list or the widget's dashboard call). */
    var summaryJson: String
        get() = rawPrefs.getString("summary", "") ?: ""
        set(v) = rawPrefs.edit().putString("summary", v).apply()

    val summary: CampaignSummary?
        get() = summaryJson.takeIf { it.isNotBlank() }?.let { try { CampaignSummary.fromJson(JSONObject(it)) } catch (e: Exception) { null } }

    var sheetUrl: String
        get() = rawPrefs.getString("sheetUrl", "") ?: ""
        set(v) = rawPrefs.edit().putString("sheetUrl", if (v.startsWith("https://docs.google.com/")) v else "").apply()

    var campaignsError: String
        get() = rawPrefs.getString("campaignsError", "") ?: ""
        set(v) = rawPrefs.edit().putString("campaignsError", v).apply()

    var links: List<LinkItem>
        get() = try { LinkItem.listFrom(JSONArray(rawPrefs.getString("links", "[]"))) } catch (e: Exception) { emptyList() }
        set(list) = rawPrefs.edit().putString("links", LinkItem.toArray(list.sortedBy { it.name.lowercase() }).toString()).apply()

    var linksError: String
        get() = rawPrefs.getString("linksError", "") ?: ""
        set(v) = rawPrefs.edit().putString("linksError", v).apply()

    var nextEventJson: String
        get() = rawPrefs.getString("nextEvent", "") ?: ""
        set(v) = rawPrefs.edit().putString("nextEvent", v).apply()

    val nextEvent: NextEvent?
        get() = nextEventJson.takeIf { it.isNotBlank() }?.let { try { NextEvent.fromJson(JSONObject(it)) } catch (e: Exception) { null } }

    /** When campaigns, team or the dashboard last came back from Google. */
    var dashSynced: Long
        get() = rawPrefs.getLong("dashSynced", 0)
        set(v) = rawPrefs.edit().putLong("dashSynced", v).apply()

    /** The screen you had open: home, campaigns, team, links, clips, shelf or settings. */
    var tab: String
        get() = rawPrefs.getString("tab", "home") ?: "home"
        set(v) = rawPrefs.edit().putString("tab", v).apply()

    fun updateClips(change: (MutableList<Clip>) -> Unit) {
        val list = clips.toMutableList()
        change(list)
        clips = list
    }

    fun update(change: (MutableList<Todo>) -> Unit) {
        val list = todos.toMutableList()
        change(list)
        todos = list
    }
}

fun Store.prefsRegister(l: SharedPreferences.OnSharedPreferenceChangeListener) = rawPrefs.registerOnSharedPreferenceChangeListener(l)
fun Store.prefsUnregister(l: SharedPreferences.OnSharedPreferenceChangeListener) = rawPrefs.unregisterOnSharedPreferenceChangeListener(l)
