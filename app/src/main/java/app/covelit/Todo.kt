package app.covelit

import org.json.JSONArray
import org.json.JSONObject

enum class Priority(val label: String, val short: String) {
    High("High", "High"), Medium("Medium", "Med"), Low("Low", "Low");

    fun next(): Priority = when (this) { High -> Medium; Medium -> Low; Low -> High }

    companion object {
        fun from(value: String?): Priority = when (value?.trim()?.lowercase()) {
            "high", "h" -> High
            "low", "l" -> Low
            else -> Medium
        }
    }
}

data class Todo(
    val id: String,
    val text: String,
    val priority: Priority,
    val completed: Boolean,
    val createdAt: String,
    val updatedAt: String,
    /** Position in the list, set when you drag tasks on the PC. Null = by priority, then oldest first. */
    val order: Double? = null,
) {
    /** Same key as Covelit PC and the script: your drag order, else priority then age. */
    val sortKey: Double
        get() = order?.takeIf { it.isFinite() } ?: (priority.ordinal * 1e13 + createdMillis())

    private fun createdMillis(): Double =
        try { java.time.Instant.parse(createdAt).toEpochMilli().toDouble() } catch (e: Exception) { 0.0 }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("text", text).put("priority", priority.label)
        .put("completed", completed).put("createdAt", createdAt).put("updatedAt", updatedAt)
        .also { o -> order?.takeIf { it.isFinite() }?.let { o.put("order", it) } }

    companion object {
        fun fromJson(o: JSONObject) = Todo(
            id = o.optString("id"),
            text = o.optString("text"),
            priority = Priority.from(o.optString("priority")),
            completed = o.optBoolean("completed"),
            createdAt = o.optString("createdAt"),
            updatedAt = o.optString("updatedAt"),
            order = if (o.has("order") && !o.isNull("order")) o.optDouble("order").takeIf { it.isFinite() } else null,
        )

        fun listFrom(array: JSONArray?): List<Todo> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { fromJson(it) }?.takeIf { it.id.isNotEmpty() }
            }
        }

        /** Same order as Covelit PC: open first in your drag order (else High to Low, oldest first), then done, newest first. */
        fun sorted(list: List<Todo>): List<Todo> = list.sortedWith(
            compareBy<Todo> { it.completed }
                .thenComparator { a, b ->
                    if (a.completed) b.updatedAt.compareTo(a.updatedAt) else a.sortKey.compareTo(b.sortKey)
                }
        )
    }
}

data class PriorityCounts(val high: Int, val medium: Int, val low: Int) {
    val total get() = high + medium + low

    /** "2 High • 3 Med • 1 Low", same wording as Covelit PC. */
    fun label(): String {
        if (total == 0) return "No tasks left"
        return listOfNotNull(
            "$high High".takeIf { high > 0 },
            "$medium Med".takeIf { medium > 0 },
            "$low Low".takeIf { low > 0 },
        ).joinToString(" \u2022 ")
    }

    companion object {
        fun of(todos: List<Todo>): PriorityCounts {
            val open = todos.filter { !it.completed }
            return PriorityCounts(
                open.count { it.priority == Priority.High },
                open.count { it.priority == Priority.Medium },
                open.count { it.priority == Priority.Low },
            )
        }
    }
}
