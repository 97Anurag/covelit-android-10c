package app.covelit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

/** Small sheet opened from the widget: type or speak a task, pick a priority, add it. */
class QuickAddActivity : Activity() {
    companion object {
        const val EXTRA_VOICE = "voice"
        private const val REQ_SPEECH = 7
    }

    private lateinit var store: Store
    private lateinit var input: EditText
    private lateinit var note: TextView
    private lateinit var chips: Map<Priority, TextView>
    private var priority = Priority.Medium

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (!store.signedIn) {
            Toast.makeText(this, R.string.connect_first, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_quick_add)
        input = findViewById(R.id.q_text)
        note = findViewById(R.id.q_note)
        chips = mapOf(
            Priority.High to findViewById(R.id.q_high),
            Priority.Medium to findViewById(R.id.q_medium),
            Priority.Low to findViewById(R.id.q_low),
        )
        chips.forEach { (p, chip) ->
            chip.text = SpannableString("\u25CF  ${p.label}").apply {
                setSpan(ForegroundColorSpan(BarRenderer.color(p)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            chip.setOnClickListener { select(p) }
        }
        select(savedInstanceState?.getString("priority")?.let { Priority.from(it) } ?: store.lastPriority)

        findViewById<TextView>(R.id.q_add).setOnClickListener { addTask() }
        findViewById<TextView>(R.id.q_inbox).setOnClickListener { sendToInbox() }
        findViewById<android.view.View>(R.id.q_mic).setOnClickListener { listen() }
        input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { addTask(); true } else false }

        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_VOICE, false)) {
            listen()
        } else {
            input.requestFocus()
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("priority", priority.label)
    }

    private fun select(p: Priority) {
        priority = p
        chips.forEach { (k, chip) ->
            chip.setBackgroundResource(if (k == p) R.drawable.chip_on else R.drawable.chip_off)
            chip.isSelected = k == p
        }
    }

    private fun listen() {
        val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your task")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(speech, REQ_SPEECH)
        } catch (e: ActivityNotFoundException) {
            note.text = "Voice typing isn't set up on this phone. Use the mic on your keyboard instead."
            input.requestFocus()
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_SPEECH) return
        val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (resultCode == RESULT_OK && !said.isNullOrEmpty()) {
            val current = input.text.toString().trim()
            val text = if (current.isEmpty()) said.replaceFirstChar { it.uppercase() } else "$current $said"
            input.setText(text)
            input.setSelection(text.length)
            note.text = "Pick a priority, then tap Add task"
        } else {
            input.requestFocus()
        }
    }

    private fun addTask() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) { input.error = "Type or say a task first"; return }
        store.lastPriority = priority
        Sync.add(this, text, priority)
        finish()
    }

    private fun sendToInbox() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) { input.error = "Paste a link or type a note first"; return }
        Sync.clipAdd(this, text, "note")
        Toast.makeText(this, "Saving to Clips…", Toast.LENGTH_SHORT).show()
        finish()
    }
}
