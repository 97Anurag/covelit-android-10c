package app.covelit

import org.json.JSONArray
import org.json.JSONObject

/** One item in Clips (CovelitSync/clips.json). kind = clip, link, note or template. */
data class Clip(
    val id: String,
    val kind: String,
    val text: String,
    val url: String?,
    val pinned: Boolean,
    val label: String?,
    val createdAt: String,
    val device: String,
) {
    val isLink get() = kind == "link" || url != null
    val isTemplate get() = kind == "template"
    val pending get() = id.startsWith("local-")

    /** What gets copied: the text, or the link when there's no text. */
    val copyText get() = if (kind == "link" && url != null) (if (text.isBlank()) url else "$text $url") else text

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("text", text).put("url", url ?: JSONObject.NULL)
        .put("pinned", pinned).put("label", label ?: JSONObject.NULL)
        .put("createdAt", createdAt).put("device", device)

    companion object {
        fun fromJson(o: JSONObject): Clip {
            val url = o.optString("url").takeIf { !o.isNull("url") && (it.startsWith("http://") || it.startsWith("https://")) }
            return Clip(
                id = o.optString("id"),
                kind = o.optString("kind", "clip").ifBlank { "clip" },
                text = o.optString("text"),
                url = url,
                pinned = o.optBoolean("pinned"),
                label = o.optString("label").takeIf { !o.isNull("label") && it.isNotBlank() },
                createdAt = o.optString("createdAt"),
                device = o.optString("device"),
            )
        }

        fun listFrom(array: JSONArray?): List<Clip> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { fromJson(it) }?.takeIf { it.id.isNotEmpty() }
            }
        }

        fun toArray(list: List<Clip>) = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }

        /** Pins first, then newest. */
        fun sorted(list: List<Clip>) = list.sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.createdAt })
    }
}

/** One file on the Shelf (CovelitSync/shelf.json). */
data class ShelfFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val driveFileId: String,
    val createdAt: String,
    val device: String,
) {
    val webLink get() = "https://drive.google.com/file/d/$driveFileId/view"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("mimeType", mimeType).put("size", size)
        .put("driveFileId", driveFileId).put("createdAt", createdAt).put("device", device)

    companion object {
        /** Phone uploads and downloads go through Google's script, which allows 15 MB. */
        const val PHONE_LIMIT = 15L * 1024 * 1024
        const val TOO_BIG = "File exceeds 15 MB phone limit"

        fun fromJson(o: JSONObject) = ShelfFile(
            id = o.optString("id"),
            name = o.optString("name").ifBlank { "file" },
            mimeType = o.optString("mimeType").ifBlank { "application/octet-stream" },
            size = o.optLong("size"),
            driveFileId = o.optString("driveFileId"),
            createdAt = o.optString("createdAt"),
            device = o.optString("device"),
        )

        fun listFrom(array: JSONArray?): List<ShelfFile> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { fromJson(it) }?.takeIf { it.id.isNotEmpty() && it.driveFileId.isNotEmpty() }
            }
        }

        fun toArray(list: List<ShelfFile>) = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }

        fun formatSize(bytes: Long): String {
            val units = arrayOf("bytes", "KB", "MB", "GB")
            var size = bytes.toDouble()
            var unit = 0
            while (size >= 1024 && unit < units.size - 1) { size /= 1024; unit++ }
            return if (unit == 0) "$bytes bytes" else String.format(java.util.Locale.US, "%.1f %s", size, units[unit]).replace(".0 ", " ")
        }
    }
}
