package app.covelit

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Data
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Every change goes through one queue, so taps reach Google in the order they were made,
 * even when the phone was offline for a while.
 */
object Sync {
    private const val QUEUE = "covelit-queue"
    private const val PERIODIC = "covelit-periodic"
    private const val SHELF_QUEUE = "covelit-shelf"
    private const val TEAM_QUEUE = "covelit-team"
    /** Ids of items kept on this phone only (no personal sync set up). */
    const val PHONE = "phone-"
    private const val TODO_QUEUE = "covelit-todos"
    private val TODO_ACTIONS = setOf("list", "todo_sync")
    /** Guards every read-modify-write of the To-Do list and its waiting changes (taps and the worker run at once). */
    val TODO_LOCK = Any()
    fun isTodoAction(action: String) = action in TODO_ACTIONS

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun personal(context: Context) = Store(context).isConfigured

    fun refresh(context: Context) { if (personal(context)) enqueue(context, "list", queue = TODO_QUEUE) }

    /** The widget's refresh: tasks, then the counter, your availability and next meeting. */
    fun refreshWidget(context: Context) {
        val store = Store(context)
        if (store.isConfigured) { enqueue(context, "list", queue = TODO_QUEUE); enqueue(context, "dashboard") }
        if (store.signedIn) { enqueue(context, "campaigns_list"); refreshTeam(context) }
    }

    /** Everything the app shows. Clips, links or tasks kept on this phone while Google couldn't be reached go up first. */
    fun refreshAll(context: Context) {
        val store = Store(context)
        if (store.isConfigured) uploadPhoneItems(context)
        if (store.isConfigured) {
            enqueue(context, "list", queue = TODO_QUEUE)
            enqueue(context, "links_list")
            enqueue(context, "clips_list")
            enqueue(context, "shelf_list")
            enqueue(context, "dashboard")
        }
        if (store.signedIn) {
            enqueue(context, "authMe", queue = TEAM_QUEUE)
            enqueue(context, "campaigns_list")
            refreshTeam(context)
        }
    }

    // ---------- Team (session token) ----------

    fun refreshTeam(context: Context) = enqueue(context, "getTeamStatus", queue = TEAM_QUEUE)

    fun setAvailability(context: Context, status: String, coveredBy: String) {
        val store = Store(context)
        // Show it at once; the script's answer replaces this.
        store.teamStatus?.let { store.teamStatusJson = TeamSync.withMyStatus(store.teamStatusJson, status, coveredBy) }
        enqueue(context, "setAvailability", extra = mapOf("status" to status, "coveredBy" to coveredBy), queue = TEAM_QUEUE)
    }

    /** Only the final level after the taps settle is sent (see MainActivity's debounce). */
    fun setPoke(context: Context, toEmployeeId: String, level: Int) =
        enqueue(context, "setPoke", extra = mapOf("toEmployeeId" to toEmployeeId, "level" to level.toString()), queue = TEAM_QUEUE)

    fun clearPoke(context: Context, pokeId: String, fromEmployeeId: String) {
        val store = Store(context)
        store.teamStatusJson = TeamSync.withoutIncoming(store.teamStatusJson, fromEmployeeId)
        Notifications.cancelPoke(context, fromEmployeeId)
        enqueue(context, "clearPoke", extra = mapOf("pokeId" to pokeId, "fromEmployeeId" to fromEmployeeId), queue = TEAM_QUEUE)
    }

    fun registerPush(context: Context, fcmToken: String) =
        enqueue(context, "registerFcmToken", extra = mapOf("fcmToken" to fcmToken), queue = TEAM_QUEUE)

    // ---------- Campaigns ----------

    fun refreshCampaigns(context: Context) {
        if (!Store(context).signedIn) return
        enqueue(context, "campaigns_list")
        refreshTeam(context)
    }

    /** Saves changed fields of one Sheet row, e.g. {"status": "It's live"} or {"pan": "ABCDE1234F"}. */
    fun campaignUpsert(context: Context, rowId: String, fields: org.json.JSONObject) =
        enqueue(context, "campaign_upsert", extra = mapOf("rowId" to rowId, "fields" to fields.toString()))

    /** Uploads a staged invoice (PDF or picture) to CovelitSync/invoices and links it to the row. */
    fun invoiceUpload(context: Context, staged: File, name: String, mimeType: String, rowId: String, creator: String) {
        val store = Store(context)
        store.uploading = store.uploading + name
        enqueue(
            context, "invoice_upload",
            extra = mapOf("name" to name, "mimeType" to mimeType, "path" to staged.absolutePath, "rowId" to rowId, "creator" to creator),
            queue = SHELF_QUEUE
        )
    }

    // ---------- Links ----------

    fun refreshLinks(context: Context) { if (personal(context)) enqueue(context, "links_list") }

    fun linkAdd(context: Context, name: String, url: String) {
        val store = Store(context)
        val synced = store.isConfigured
        store.links = store.links + LinkItem((if (synced) "local-" else PHONE) + UUID.randomUUID(), name.ifBlank { url }, url)
        if (synced) enqueue(context, "link_add", extra = mapOf("name" to name, "url" to url))
    }

    fun linkDelete(context: Context, id: String) {
        if (id.startsWith("local-")) return
        val store = Store(context)
        store.links = store.links.filter { it.id != id }
        if (!id.startsWith(PHONE)) enqueue(context, "link_delete", id = id)
    }

    fun add(context: Context, text: String, priority: Priority) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!personal(context)) {
            val now = java.time.Instant.now().toString()
            synchronized(TODO_LOCK) { Store(context).update { it.add(Todo(PHONE + UUID.randomUUID(), clean, priority, false, now, now)) } }
            CovelitWidget.updateAll(context)
            return
        }
        queueTodo(context, TodoOp(TodoOp.newId(), "add", clientId = TodoOp.newId(), text = clean, priority = priority.label))
    }

    /** Your drag order. Only the moved task changes (it takes a key between its new neighbours), like Covelit PC. */
    fun reorder(context: Context, id: String, order: Double) {
        if (!order.isFinite()) return
        todoChange(context, id, { it.copy(order = order) }) { TodoOp(TodoOp.newId(), "order", id = id, order = order) }
    }

    /**
     * One To-Do change: shown at once, saved in the waiting list (so no answer from Google can undo it),
     * then sent with any others in one todo_batch about half a second later.
     */
    private fun queueTodo(context: Context, op: TodoOp) {
        val store = Store(context)
        synchronized(TODO_LOCK) {
            store.todoOps = store.todoOps + op
            store.todos = TodoOp.overlay(store.todos, listOf(op))
        }
        CovelitWidget.updateAll(context)
        enqueue(context, "todo_sync", queue = TODO_QUEUE, delayMs = 500)
    }

    /** Phone-only tasks change here; synced ones go through the waiting list. Tasks still being added can't change yet. */
    private fun todoChange(context: Context, id: String, local: (Todo) -> Todo, op: () -> TodoOp) {
        if (id.startsWith("local-")) return
        if (id.startsWith(PHONE) || !personal(context)) {
            synchronized(TODO_LOCK) {
                Store(context).update { list -> val i = list.indexOfFirst { it.id == id }; if (i >= 0) list[i] = local(list[i]) }
            }
            CovelitWidget.updateAll(context)
            return
        }
        queueTodo(context, op())
    }

    /**
     * Google's list with every still-waiting change applied on top. [askedAt] is when the request left: a list asked
     * for before your last saved batch is older than what you see, so it is ignored.
     */
    fun applyServerTodos(store: Store, arr: org.json.JSONArray, askedAt: Long = Long.MAX_VALUE, wrote: Boolean = false) {
        synchronized(TODO_LOCK) {
            if (!wrote && askedAt < store.lastTodoWrite) return
            if (wrote) store.lastTodoWrite = System.currentTimeMillis()
            store.todosServerJson = arr.toString()
            store.todos = TodoOp.overlay(Todo.listFrom(arr), store.todoOps)
        }
        store.lastSynced = System.currentTimeMillis()
    }

    /** Sends what was kept on this phone only (before sign-in, or while Google couldn't be reached) to your folder, once. */
    fun uploadPhoneItems(context: Context) {
        val store = Store(context)
        if (!store.isConfigured) return
        val todos = store.todos.filter { it.id.startsWith(PHONE) && !it.completed }
        store.update { list -> list.removeAll { it.id.startsWith(PHONE) } }
        todos.forEach { add(context, it.text, it.priority) }
        val clips = store.clips.filter { it.id.startsWith(PHONE) }
        store.updateClips { list -> list.removeAll { it.id.startsWith(PHONE) } }
        clips.reversed().forEach { clipAdd(context, it.text, if (it.kind == "link") "clip" else it.kind) }
        val links = store.links.filter { it.id.startsWith(PHONE) }
        store.links = store.links.filter { !it.id.startsWith(PHONE) }
        links.forEach { linkAdd(context, it.name, it.url) }
    }

    /** Sends the state you see (done or not), so two quick taps or a retry can't flip it the wrong way. */
    fun toggle(context: Context, id: String) {
        val t = Store(context).todos.firstOrNull { it.id == id } ?: return
        val done = !t.completed
        todoChange(context, id, { it.copy(completed = done) }) { TodoOp(TodoOp.newId(), "set", id = id, completed = done) }
    }

    fun cycle(context: Context, id: String) {
        val t = Store(context).todos.firstOrNull { it.id == id } ?: return
        val next = t.priority.next()
        todoChange(context, id, { it.copy(priority = next) }) { TodoOp(TodoOp.newId(), "priority", id = id, priority = next.label) }
    }

    fun delete(context: Context, id: String) {
        if (id.startsWith("local-")) return
        if (id.startsWith(PHONE) || !personal(context)) {
            synchronized(TODO_LOCK) { Store(context).update { list -> list.removeAll { it.id == id } } }
            CovelitWidget.updateAll(context)
            return
        }
        queueTodo(context, TodoOp(TodoOp.newId(), "delete", id = id))
    }

    // ---------- Clips ----------

    fun refreshClips(context: Context) { if (personal(context)) enqueue(context, "clips_list") }

    /** kind: clip (from the clipboard), note (shared or typed) or template. Links are found by the script. */
    fun clipAdd(context: Context, text: String, kind: String) {
        val clean = text.trim().take(20_000)
        if (clean.isEmpty()) return
        val url = Regex("https?://\\S+").find(clean)?.value
        val synced = personal(context)
        Store(context).updateClips {
            it.add(0, Clip((if (synced) "local-" else PHONE) + UUID.randomUUID(), if (url != null && kind != "template") "link" else kind,
                clean, url, false, null, java.time.Instant.now().toString(), "Android"))
        }
        if (synced) enqueue(context, "clip_add", text = clean, extra = mapOf("kind" to kind))
    }

    fun clipPin(context: Context, id: String, pinned: Boolean) {
        if (id.startsWith("local-")) return // still on its way to Google
        Store(context).updateClips { list ->
            val i = list.indexOfFirst { it.id == id }
            if (i >= 0) list[i] = list[i].copy(pinned = pinned)
        }
        if (!id.startsWith(PHONE)) enqueue(context, "clip_pin", id = id, extra = mapOf("pinned" to pinned.toString()))
    }

    fun clipDelete(context: Context, id: String) {
        if (id.startsWith("local-")) return
        Store(context).updateClips { list -> list.removeAll { it.id == id } }
        if (!id.startsWith(PHONE)) enqueue(context, "clip_delete", id = id)
    }

    // ---------- Shelf ----------

    fun refreshShelf(context: Context) { if (personal(context)) enqueue(context, "shelf_list") }

    fun shelfDelete(context: Context, id: String) {
        val store = Store(context)
        store.shelf = store.shelf.filter { it.id != id }
        enqueue(context, "shelf_delete", id = id)
    }

    /** Uploads a file that was copied into the app's own folder (see ShelfFiles.stage). */
    fun shelfUpload(context: Context, staged: File, name: String, mimeType: String) {
        val store = Store(context)
        store.uploading = store.uploading + name
        enqueue(
            context, "shelf_upload",
            extra = mapOf("name" to name, "mimeType" to mimeType, "path" to staged.absolutePath),
            queue = SHELF_QUEUE
        )
    }

    private fun enqueue(
        context: Context, action: String, id: String = "", text: String = "", priority: String = "",
        extra: Map<String, String> = emptyMap(), queue: String = QUEUE, delayMs: Long = 0,
    ) {
        val data = Data.Builder()
            .putString("action", action).putString("id", id).putString("text", text).putString("priority", priority)
        extra.forEach { (k, v) -> data.putString(k, v) }
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(data.build())
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .also { if (delayMs > 0) it.setInitialDelay(delayMs, TimeUnit.MILLISECONDS) }
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(queue, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Keeps the widget fresh in the background (Android allows every 15 minutes at most). */
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
            .setInputData(Data.Builder().putString("action", "list").putBoolean("background", true).build())
            .setConstraints(online)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    /** Sign-out: drop everything still waiting to go to Google. */
    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        listOf(QUEUE, SHELF_QUEUE, TEAM_QUEUE, TODO_QUEUE, PERIODIC).forEach { wm.cancelUniqueWork(it) }
    }

    fun toast(context: Context, message: String) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private companion object {
        /** Reads: a problem is shown in the app, not as a pop-up. */
        val READS = setOf("campaigns_list", "links_list", "dashboard", "getTeamStatus", "authMe", "registerFcmToken")
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val store = Store(ctx)
        val action = inputData.getString("action") ?: "list"
        val background = inputData.getBoolean("background", false)
        val team = action in CovelitApi.SESSION_ACTIONS
        if (team && !store.signedIn) return Result.success()
        if (!team && !store.isConfigured) {
            // Periodic refresh with no personal sync: keep the team side fresh instead.
            if (background && store.signedIn) { Sync.refreshWidget(ctx) }
            return Result.success()
        }

        val reserved = setOf("action", "background", "path")
        val params = inputData.keyValueMap
            .filter { it.key !in reserved && it.value is String && (it.value as String).isNotEmpty() }
            .mapValues { it.value as String }
            .toMutableMap()
        val todo = Sync.isTodoAction(action)
        val staged = inputData.getString("path")?.let { File(it) }

        if (todo) {
            store.syncing = true
            CovelitWidget.updateAll(ctx)
        }
        var sentOps: List<TodoOp> = emptyList()
        try {
            // All waiting To-Do changes go up together; later workers in the queue find nothing left and stop.
            val askedAt = System.currentTimeMillis()
            sentOps = if (action == "todo_sync") synchronized(Sync.TODO_LOCK) { store.todoOps } else emptyList()
            if (action == "todo_sync" && sentOps.isEmpty()) return Result.success()
            val json = when {
                action == "todo_sync" -> CovelitApi.personal(store, "todo_batch",
                    mapOf("ops" to org.json.JSONArray().also { a -> sentOps.forEach { a.put(it.toWire()) } }.toString()))
                action == "shelf_upload" || action == "invoice_upload" -> upload(store, staged, params, action)
                team -> CovelitApi.session(store.teamUrl, store.token, action, params)
                else -> CovelitApi.personal(store, action, params)
            }
            if (sentOps.isNotEmpty()) synchronized(Sync.TODO_LOCK) {
                val sent = sentOps.map { it.opId }.toSet()
                store.todoOps = store.todoOps.filter { it.opId !in sent }
            }
            json.optJSONArray("todos")?.let { Sync.applyServerTodos(store, it, askedAt, wrote = sentOps.isNotEmpty()) }
            store.lastSuccess = System.currentTimeMillis()
            json.optJSONArray("clips")?.let { arr ->
                // Keep items still waiting in the queue (and ones kept here until Google can be reached), not the one just saved.
                val pending = store.clips.filter { (it.pending || it.id.startsWith(Sync.PHONE)) && !(action == "clip_add" && it.text == params["text"]) }
                store.clips = pending + Clip.listFrom(arr)
            }
            json.optJSONArray("shelf")?.let { store.shelf = ShelfFile.listFrom(it) }
            applyPhase9(store, action, json, params)
            TeamSync.apply(ctx, store, action, json, params)
            if (background && action == "list") {
                // The widget's counter, availability and next meeting refresh with the tasks.
                try { applyPhase9(store, "dashboard", CovelitApi.personal(store, "dashboard"), params) } catch (_: Exception) { }
                if (store.signedIn) Sync.refreshWidget(ctx)
            }
            if (todo) store.lastError = ""
            json.optString("message").takeIf { it.isNotBlank() && !background && action != "dashboard" }?.let { Sync.toast(ctx, it) }
            finishUpload(store, staged, params)
            return Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // WorkManager stopped this job (for example at sign-out): nothing to show
        } catch (e: SignedOutException) {
            // DEACTIVATED (wipe), an ended session, or a sign-in from before the Phone Code (personal actions use the token too).
            Session.signOut(ctx, e.wipe, e.message ?: "")
            finishUpload(store, staged, params)
            return Result.success()
        } catch (e: CovelitException) {
            val message = e.message ?: "Something went wrong"
            if (action == "getTeamStatus") store.teamError = message
            if (todo) store.lastError = message
            if (sentOps.isNotEmpty()) synchronized(Sync.TODO_LOCK) {
                // Google refused these changes (a fix is needed): drop them, then show what Google really has.
                val sent = sentOps.map { it.opId }.toSet()
                store.todoOps = store.todoOps.filter { it.opId !in sent }
            }
            if (action == "campaigns_list") store.campaignsError = message
            if (action == "links_list") store.linksError = message
            if (!background && action !in READS) Sync.toast(ctx, message)
            if (action !in setOf("list", "clips_list", "shelf_list") && action !in READS) reloadQuietly(store, action)
            dropPending(store, action, params)
            finishUpload(store, staged, params)
            return Result.success() // a fix is needed, retrying won't help
        } catch (e: IOException) {
            if (action == "todo_sync") {
                // Offline or Google busy: the changes stay waiting (and on screen) and go with the next try.
                if (runAttemptCount < 8) return Result.retry()
                store.lastError = "Waiting for the internet. Your changes will sync"
                return Result.success()
            }
            val keepable = action == "clip_add" || action == "link_add"
            if (runAttemptCount < (if (keepable) 8 else 4)) return Result.retry()
            if (todo) store.lastError = "Can't reach Google. Tap refresh to try again"
            if (keepable) {
                // Never lose a clip or link: it stays on this phone and goes up the next time the app syncs.
                keepForLater(store, action, params)
                finishUpload(store, staged, params)
                return Result.success()
            }
            if (!background && !action.endsWith("list") && action !in READS) Sync.toast(ctx, "Couldn't reach Google. Your change wasn't saved")
            dropPending(store, action, params)
            finishUpload(store, staged, params)
            return Result.success()
        } catch (e: Exception) {
            if (todo) store.lastError = "Something went wrong: ${e.message}"
            else if (!background && action !in READS) Sync.toast(ctx, "Something went wrong: ${e.message}")
            dropPending(store, action, params)
            finishUpload(store, staged, params)
            return Result.success()
        } finally {
            if (todo) {
                store.syncing = false
                CovelitWidget.updateAll(ctx)
            }
        }
    }

    /** Sends a staged file (Shelf or invoice) as base64, through the script (15 MB at most). */
    private suspend fun upload(store: Store, staged: File?, params: MutableMap<String, String>, action: String): org.json.JSONObject {
        if (staged == null || !staged.exists()) throw CovelitException("The file to upload is gone. Pick it again")
        if (staged.length() > ShelfFile.PHONE_LIMIT) throw CovelitException(ShelfFile.TOO_BIG)
        params["data"] = android.util.Base64.encodeToString(staged.readBytes(), android.util.Base64.NO_WRAP)
        return if (action in CovelitApi.SESSION_ACTIONS) CovelitApi.session(store.teamUrl, store.token, action, params, json = true, timeoutMs = 180_000)
        else CovelitApi.personal(store, action, params, json = true, timeoutMs = 180_000)
    }

    /** Saves what Phase 9 actions send back: campaigns, links, team availability, the widget dashboard. */
    private fun applyPhase9(store: Store, action: String, json: org.json.JSONObject, params: Map<String, String>) {
        var dash = false
        if (json.has("campaigns") && json.has("summary")) {
            store.campaignsJson = json.toString()
            store.summaryJson = json.optJSONObject("summary")?.toString() ?: ""
            store.sheetUrl = json.optString("sheetUrl")
            store.campaignsError = ""
            dash = true
        }
        json.optJSONArray("links")?.let { arr ->
            // Keep links still on their way (and ones kept here until Google can be reached), not the one just saved.
            val pending = store.links.filter { (it.pending || it.id.startsWith(Sync.PHONE)) && !(action == "link_add" && it.url == params["url"]) }
            store.links = pending + LinkItem.listFrom(arr)
            store.linksError = ""
        }
        if (action == "dashboard") {
            // Personal dashboard: only the next meeting (the counter comes from your team campaigns when signed in).
            if (!store.signedIn) {
                json.optJSONObject("summary")?.let { store.summaryJson = it.toString() }
                if (json.has("sheetUrl")) store.sheetUrl = json.optString("sheetUrl")
            }
            store.nextEventJson = json.optJSONObject("nextEvent")?.toString() ?: ""
            dash = true
        }
        if (dash) {
            store.dashSynced = System.currentTimeMillis()
            CovelitWidget.updateAll(applicationContext)
        }
    }

    /** Offline for a long time: the clip or link stays here (as a phone item) and is sent again by the next full sync. */
    private fun keepForLater(store: Store, action: String, params: Map<String, String>) {
        if (action == "clip_add") store.clips = store.clips.map { if (it.pending && it.text == params["text"]) it.copy(id = Sync.PHONE + UUID.randomUUID()) else it }
        if (action == "link_add") store.links = store.links.map { if (it.pending && it.url == params["url"]) it.copy(id = Sync.PHONE + UUID.randomUUID()) else it }
    }

    /** A clip that couldn't be saved shouldn't stay on screen as "saving…". */
    private fun dropPending(store: Store, action: String, params: Map<String, String>) {
        if (action == "clip_add") store.clips = store.clips.filter { !(it.pending && it.text == params["text"]) }
        if (action == "link_add") store.links = store.links.filter { !(it.pending && it.url == params["url"]) }
    }

    private fun finishUpload(store: Store, staged: File?, params: Map<String, String>) {
        if (staged == null) return
        staged.delete()
        params["name"]?.let { store.uploading = store.uploading - it }
    }

    /** After a refused change, show what Google really has. */
    private suspend fun reloadQuietly(store: Store, action: String) {
        try {
            when {
                action.startsWith("clip") -> CovelitApi.personal(store, "clips_list")
                    .optJSONArray("clips")?.let { store.clips = Clip.listFrom(it) }
                action.startsWith("shelf") -> CovelitApi.personal(store, "shelf_list")
                    .optJSONArray("shelf")?.let { store.shelf = ShelfFile.listFrom(it) }
                action.startsWith("campaign") || action == "invoice_upload" ->
                    applyPhase9(store, "campaigns_list", CovelitApi.session(store.teamUrl, store.token, "campaigns_list"), emptyMap())
                action.startsWith("link") -> applyPhase9(store, "links_list", CovelitApi.personal(store, "links_list"), emptyMap())
                action in CovelitApi.SESSION_ACTIONS -> Sync.refreshTeam(applicationContext)
                else -> CovelitApi.personal(store, "list")
                    .optJSONArray("todos")?.let { Sync.applyServerTodos(store, it) }
            }
        } catch (_: Exception) {
        }
    }
}
