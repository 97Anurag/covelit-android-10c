package app.covelit

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Getting files onto the Shelf from this phone, and opening Shelf files here. */
object ShelfFiles {
    data class Picked(val name: String, val size: Long, val mimeType: String)

    /** Name, size (-1 if unknown) and type of a file another app shared or you picked. */
    fun describe(context: Context, uri: Uri): Picked {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                    if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
        } catch (_: Exception) {
        }
        val type = context.contentResolver.getType(uri) ?: "application/octet-stream"
        return Picked(name.ifBlank { "file" }, size, type)
    }

    /**
     * Copies the file into the app's own folder so it can upload in the background.
     * Returns the copy, or an error message (for example when it's over 15 MB).
     */
    fun stage(context: Context, uri: Uri, picked: Picked): Pair<File?, String?> {
        if (picked.size > ShelfFile.PHONE_LIMIT) return null to ShelfFile.TOO_BIG
        val dir = File(context.filesDir, "shelf-upload").apply { mkdirs() }
        val out = File(dir, UUID.randomUUID().toString())
        return try {
            var total = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > ShelfFile.PHONE_LIMIT) {
                            output.close()
                            out.delete()
                            return null to ShelfFile.TOO_BIG
                        }
                        output.write(buffer, 0, n)
                    }
                }
            } ?: return null to "Couldn't read that file"
            out to null
        } catch (e: Exception) {
            out.delete()
            null to "Couldn't read that file"
        }
    }

    /** Saves downloaded bytes and opens them in an app that can show them. */
    fun open(context: Context, file: ShelfFile, bytes: ByteArray): String? {
        val dir = File(context.cacheDir, "shelf/${file.id}").apply { mkdirs() }
        val safe = file.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val local = File(dir, safe)
        local.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", local)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, file.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(Intent.createChooser(view, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (e: ActivityNotFoundException) {
            "No app on this phone opens this kind of file"
        }
    }

    fun openLink(context: Context, url: String): String? = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: ActivityNotFoundException) {
        "No browser on this phone can open the link"
    }
}
