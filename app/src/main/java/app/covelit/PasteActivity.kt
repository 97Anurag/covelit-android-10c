package app.covelit

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * No screen of its own.
 * - From the widget's paste button or the Save Clip tile: saves what's on the clipboard to Clips.
 * - From Android's Share menu: a link or text goes to Clips, a file goes to the Shelf.
 * (Android only lets an app read the clipboard while it's on screen, which is why this exists.)
 */
class PasteActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Store(this).signedIn) {
            Toast.makeText(this, R.string.connect_first, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return // wait for focus, then read the clipboard

        done = true
        val stream = sharedStream()
        if (stream != null) {
            saveFile(stream)
            return
        }
        val shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val text = when {
            shared.isEmpty() -> subject
            subject.isNotEmpty() && !shared.contains(subject) && !shared.startsWith("http") -> "$subject\n$shared"
            else -> shared
        }
        saveText(text, "note")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done || isFinishing) return
        done = true
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty() else ""
        saveText(text, "clip")
    }

    private fun saveText(text: String, kind: String) {
        if (text.isEmpty()) {
            Toast.makeText(this, "Nothing to save. Copy a link or some text first.", Toast.LENGTH_SHORT).show()
        } else {
            Sync.clipAdd(this, text, kind)
            Toast.makeText(this, "Saving to Clips…", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    @Suppress("DEPRECATION")
    private fun sharedStream(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri

    /** Copies the shared file here (while Android still lets us read it), then uploads it to the Shelf. */
    private fun saveFile(uri: Uri) {
        if (!Store(this).isConfigured) {
            Toast.makeText(this, "Shelf keeps files in your own Google Drive. Add personal sync in Covelit Settings › Advanced first.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val picked = ShelfFiles.describe(this, uri)
        if (picked.size > ShelfFile.PHONE_LIMIT) {
            Toast.makeText(this, ShelfFile.TOO_BIG, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val app = applicationContext
        Thread {
            val (staged, error) = ShelfFiles.stage(app, uri, picked)
            runOnUiThread {
                if (staged != null) {
                    Sync.shelfUpload(app, staged, picked.name, picked.mimeType)
                    Toast.makeText(app, "Uploading ${picked.name} to your Shelf…", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(app, error ?: "Couldn't read that file", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_SAVE_CLIP = "app.covelit.action.SAVE_CLIP"
    }
}
