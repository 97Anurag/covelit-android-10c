package app.covelit

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

/** Email + 6-digit PIN (authLogin). The Web app URL and the owner secret sit under a closed Advanced section. */
class LoginActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: Store
    private lateinit var email: EditText
    private lateinit var pin: EditText
    private lateinit var url: EditText
    private lateinit var pUrl: EditText
    private lateinit var pSecret: EditText
    private lateinit var status: TextView
    private lateinit var signIn: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (store.signedIn) { openMain(); return }
        setContentView(R.layout.activity_login)
        CovelitTheme.of(store.theme).apply(this, findViewById(R.id.l_root))

        email = findViewById(R.id.l_email)
        pin = findViewById(R.id.l_pin)
        url = findViewById(R.id.l_url)
        pUrl = findViewById(R.id.l_p_url)
        pSecret = findViewById(R.id.l_p_secret)
        status = findViewById(R.id.l_status)
        signIn = findViewById(R.id.l_signin)

        email.setText(store.lastEmail)
        url.setText(store.teamUrlOverride)
        pUrl.setText(store.url)
        pSecret.setText(store.secret)
        if (store.lastEmail.isNotBlank()) pin.requestFocus()

        val adv = findViewById<View>(R.id.l_adv)
        val toggle = findViewById<TextView>(R.id.l_adv_toggle)
        // Admins open it; it opens by itself only when no team URL is built in yet.
        fun showAdv(open: Boolean) {
            adv.visibility = if (open) View.VISIBLE else View.GONE
            toggle.text = if (open) "Advanced (admin) ▾" else "Advanced (admin) ▸"
        }
        showAdv(store.teamUrl.isBlank())
        toggle.setOnClickListener { showAdv(adv.visibility != View.VISIBLE) }

        pin.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { signIn(); true } else false }
        signIn.setOnClickListener { signIn() }

        intent?.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }?.let { show(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun signIn() {
        if (busy) return
        val e = email.text.toString().trim()
        val p = pin.text.toString().trim()
        val teamOverride = url.text.toString().trim()
        val personalUrl = pUrl.text.toString().trim()
        val personalSecret = pSecret.text.toString().trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()) { show("Type your work email"); email.requestFocus(); return }
        if (!Regex("^\\d{6}$").matches(p)) { show("Your PIN has 6 digits"); pin.requestFocus(); return }
        if (teamOverride.isNotEmpty()) CovelitApi.checkUrl(teamOverride)?.let { show(it); return }
        if (personalUrl.isNotEmpty() || personalSecret.isNotEmpty()) {
            CovelitApi.checkUrl(personalUrl)?.let { show("Personal sync: $it"); return }
            if (personalSecret.isEmpty()) { show("Personal sync: paste the phone secret too, or clear both"); return }
        }
        val teamUrl = teamOverride.ifBlank { BuildConfig.TEAM_SCRIPT_URL }
        if (teamUrl.isBlank()) { show("Open Advanced and paste the team Web app URL from your admin"); return }

        busy = true
        signIn.text = "Signing in…"
        status.visibility = View.GONE
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(pin.windowToken, 0)
        scope.launch {
            try {
                val json = CovelitApi.login(teamUrl, e, p)
                store.teamUrlOverride = teamOverride
                val hadPersonal = store.isConfigured
                store.url = personalUrl
                store.secret = personalSecret
                Session.applyLogin(this@LoginActivity, json, e)
                if (store.isConfigured && !hadPersonal) Sync.uploadPhoneItems(this@LoginActivity)
                openMain()
            } catch (ex: SignedOutException) {
                if (ex.wipe) store.wipe() // turned off by the admin: keep nothing on this phone
                show(ex.message ?: "Your Covelit access is turned off. Ask your admin.")
            } catch (ex: CovelitException) {
                show(ex.message ?: "That didn't work")
                if (ex.code == "WRONG_LOGIN") { pin.setText(""); pin.requestFocus() }
            } catch (ex: IOException) {
                show("Can't reach Google. Check your internet and try again.")
            } catch (ex: Exception) {
                show("That didn't work: ${ex.message}")
            } finally {
                busy = false
                if (!isFinishing) signIn.text = "Sign in"
            }
        }
    }

    private fun show(text: String) {
        status.visibility = View.VISIBLE
        status.text = text
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    companion object {
        const val EXTRA_MESSAGE = "message"
    }
}
