package app.covelit

import org.json.JSONArray
import org.json.JSONObject

/** Small edits to the saved getTeamStatus answer, so taps show at once before the script answers. */
object TeamSync {
    /** Saves what the team actions send back: you, your config, a fresh token, the team and pokes. */
    fun apply(context: android.content.Context, store: Store, action: String, json: JSONObject, params: Map<String, String>) {
        json.optJSONObject("employee")?.let { if (Employee.fromJson(it) != null) store.employeeJson = it.toString() }
        json.optJSONObject("config")?.let { store.configJson = it.toString() }
        if (action == "authMe") json.optString("token").takeIf { it.isNotBlank() }?.let { store.token = it }
        if (json.has("incomingPokes") && json.has("team")) {
            if (json.toString() != store.teamStatusJson) store.teamStatusJson = json.toString()
            if (store.teamError.isNotEmpty()) store.teamError = ""
            CovelitWidget.updateAll(context)
        }
        if (action == "registerFcmToken") store.fcmSent = params["fcmToken"] ?: ""
        if (action in setOf("setAvailability", "setPoke", "clearPoke")) Sync.refreshTeam(context)
        if (action == "uploadProfilePhoto") json.optString("dpUrl").takeIf { it.isNotBlank() }?.let { url ->
            store.employee?.let { me ->
                store.employeeJson = JSONObject(store.employeeJson).put("dpUrl", url).toString()
                Avatars.forget(context, me.employeeId)
            }
        }
    }

    /** One getTeamStatus (and your To-Do) while the app is open, every 15 s. Errors stay quiet; DEACTIVATED signs you out. */
    suspend fun poll(context: android.content.Context) {
        val store = Store(context)
        if (!store.signedIn) return
        // Your own To-Do from Drive (changes made on the PC), unless your own changes are still on their way.
        if (store.isConfigured && store.todoOps.isEmpty()) {
            try {
                val askedAt = System.currentTimeMillis()
                CovelitApi.call(store.personalUrl, store.secret, "list").optJSONArray("todos")?.let {
                    Sync.applyServerTodos(store, it, askedAt)
                    store.lastSuccess = System.currentTimeMillis()
                    CovelitWidget.updateAll(context)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        try {
            apply(context, store, "getTeamStatus", CovelitApi.session(store.teamUrl, store.token, "getTeamStatus"), emptyMap())
            store.lastSuccess = System.currentTimeMillis()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            Session.signOut(context, e.wipe, e.message ?: "")
        } catch (_: Exception) {
        }
    }

    fun withMyStatus(json: String, status: String, coveredBy: String): String = edit(json) { o ->
        val team = o.optJSONArray("team") ?: JSONArray()
        val names = team.objects().associate { it.optString("employeeId") to it.optString("name") }
        val me = o.optJSONObject("me")
        val myId = me?.optString("employeeId") ?: team.objects().firstOrNull { it.optBoolean("isMe") }?.optString("employeeId")
        fun apply(row: JSONObject) {
            row.put("status", status)
            row.put("coveredBy", if (status == "Away") coveredBy else "")
            row.put("coveredByName", if (status == "Away") names[coveredBy].orEmpty() else "")
        }
        me?.let { apply(it) }
        team.objects().filter { it.optString("employeeId") == myId }.forEach { apply(it) }
    }

    fun withoutIncoming(json: String, fromEmployeeId: String): String = edit(json) { o ->
        val keep = JSONArray()
        o.optJSONArray("incomingPokes").objects().filter { it.optString("fromEmployeeId") != fromEmployeeId }.forEach { keep.put(it) }
        o.put("incomingPokes", keep)
    }

    fun withOutgoing(json: String, toEmployeeId: String, level: Int): String = edit(json) { o ->
        val list = JSONArray()
        o.optJSONArray("outgoingPokes").objects().filter { it.optString("toEmployeeId") != toEmployeeId }.forEach { list.put(it) }
        if (level in 1..3) list.put(JSONObject().put("pokeId", "").put("toEmployeeId", toEmployeeId).put("level", level))
        o.put("outgoingPokes", list)
    }

    private fun edit(json: String, change: (JSONObject) -> Unit): String {
        if (json.isBlank()) return json
        return try { JSONObject(json).also(change).toString() } catch (e: Exception) { json }
    }
}
