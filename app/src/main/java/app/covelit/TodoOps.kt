package app.covelit

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * To-Do changes waiting to reach Google, in tap order. Every answer from the script is shown with these
 * still applied on top, so a slower, older answer can never undo a tick or bring back a deleted task.
 * They go up together in one todo_batch call, and each change is idempotent (set, not flip).
 */
data class TodoOp(
    val opId: String,
    val op: String,          // add, set, priority, delete, order
    val id: String = "",
    val clientId: String = "",
    val text: String = "",
    val priority: String = "",
    val completed: Boolean = false,
    val order: Double = 0.0,
) {
    fun toJson(): JSONObject = JSONObject().put("opId", opId).put("op", op).put("id", id).put("clientId", clientId)
        .put("text", text).put("priority", priority).put("completed", completed).put("order", order)

    /** What the script reads (no opId). */
    fun toWire(): JSONObject = JSONObject().put("op", op).also { o ->
        when (op) {
            "add" -> o.put("clientId", clientId).put("text", text).put("priority", priority)
            "set" -> o.put("id", id).put("completed", completed)
            "priority" -> o.put("id", id).put("priority", priority)
            "order" -> o.put("id", id).put("order", order)
            else -> o.put("id", id)
        }
    }

    companion object {
        fun newId() = UUID.randomUUID().toString().replace("-", "").take(20)

        fun fromJson(o: JSONObject) = TodoOp(
            o.optString("opId"), o.optString("op"), o.optString("id"), o.optString("clientId"), o.optString("text"),
            o.optString("priority"), o.optBoolean("completed"), o.optDouble("order", 0.0),
        )

        fun listFrom(text: String): List<TodoOp> = try {
            val a = JSONArray(text.ifBlank { "[]" })
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::fromJson) }
        } catch (e: Exception) {
            emptyList()
        }

        fun toArray(list: List<TodoOp>) = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }

        /** The script's list with the waiting changes applied on top. */
        fun overlay(server: List<Todo>, pending: List<TodoOp>): List<Todo> {
            val list = server.distinctBy { it.id }.toMutableList()
            val now = java.time.Instant.now().toString()
            for (op in pending) {
                when (op.op) {
                    "add" -> if (list.none { it.clientId == op.clientId || it.id == "local-" + op.clientId }) {
                        list.add(Todo("local-" + op.clientId, op.text, Priority.from(op.priority), false, now, now, clientId = op.clientId))
                    }
                    "delete" -> list.removeAll { it.id == op.id }
                    else -> {
                        val i = list.indexOfFirst { it.id == op.id }
                        if (i < 0) continue
                        list[i] = when (op.op) {
                            "set" -> list[i].copy(completed = op.completed, updatedAt = now)
                            "priority" -> list[i].copy(priority = Priority.from(op.priority))
                            "order" -> list[i].copy(order = op.order)
                            else -> list[i]
                        }
                    }
                }
            }
            return list
        }
    }
}
