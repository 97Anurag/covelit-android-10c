package app.covelit

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject
import kotlin.math.abs

class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private lateinit var theme: CovelitTheme
    private val dp get() = resources.displayMetrics.density

    // To-Do
    private lateinit var bar: PriorityBarView
    private lateinit var label: TextView
    private lateinit var synced: TextView
    private lateinit var list: LinearLayout
    private lateinit var empty: TextView
    // Personal sync (Settings › Advanced)
    private lateinit var url: EditText
    private lateinit var secret: EditText
    private lateinit var status: TextView
    // Screens
    private lateinit var cards: Map<String, View>
    private lateinit var scroll: ScrollView
    private lateinit var drawer: View
    private lateinit var scrim: View
    private var drawerOpen = false
    // Clips, Shelf, Campaigns, Links
    private lateinit var filters: Map<String, TextView>
    private lateinit var clipList: LinearLayout
    private lateinit var clipEmpty: TextView
    private lateinit var shelfList: LinearLayout
    private lateinit var shelfEmpty: TextView
    private lateinit var shelfStatus: TextView
    private lateinit var campList: LinearLayout
    private lateinit var campEmpty: TextView
    private lateinit var campCounter: TextView
    private lateinit var campMonth: TextView
    private lateinit var campIncentive: TextView
    private lateinit var campFilters: Map<String, TextView>
    private lateinit var linkList: LinearLayout
    private lateinit var linkEmpty: TextView
    private lateinit var linkName: EditText
    private lateinit var linkUrl: EditText
    private lateinit var lastSyncedText: TextView

    private var tab = TAB_HOME
    private var filter = "recent"
    private var campFilter = "all"
    /** Accordion: one campaign open at a time; leaving Campaigns closes it. */
    private var campOpen: String? = null
    private var campSignature = ""
    private var invoiceRow: String? = null
    private var invoiceCreator: String = ""
    private var addDeal = "Paid"
    private var addPlatform = "IG"
    private var dragging = false
    private var renderQueued = false
    private var pollJob: Job? = null
    private var pokeStackSignature = ""
    private var meetingsCache: List<Meeting> = emptyList()
    private var meetingsAt = 0L
    private var meetingsLoaded = false

    /** Poke levels you are tapping through, shown until the script has the final one. id -> (level, time). */
    private val pokeDraft = mutableMapOf<String, Pair<Int, Long>>()
    private val pokeSend = mutableMapOf<String, Runnable>()

    // Redraw whenever the background sync saves something (coalesced to one frame).
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if ((key == "token" || key == null) && !store.signedIn) { goToLogin(); return@OnSharedPreferenceChangeListener }
        if (key == "theme") applyTheme()
        scheduleRender()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (!store.signedIn) { goToLogin(); return }
        setContentView(R.layout.activity_main)
        Notifications.createChannels(this)

        bar = findViewById(R.id.m_bar)
        label = findViewById(R.id.m_label)
        synced = findViewById(R.id.m_synced)
        list = findViewById(R.id.m_list)
        empty = findViewById(R.id.m_empty)
        url = findViewById(R.id.m_url)
        secret = findViewById(R.id.m_secret)
        status = findViewById(R.id.m_status)
        scroll = findViewById(R.id.m_scroll)
        drawer = findViewById(R.id.m_drawer)
        scrim = findViewById(R.id.m_scrim)

        url.setText(store.url)
        secret.setText(store.secret)
        findViewById<EditText>(R.id.m_team_url).setText(store.teamUrlOverride)

        cards = mapOf(
            TAB_HOME to findViewById(R.id.m_tasks_card), "home_cal" to findViewById(R.id.m_cal_card), "home_inc" to findViewById(R.id.m_inc_card),
            TAB_CAMPAIGNS to findViewById(R.id.m_campaigns_card), TAB_TEAM to findViewById(R.id.m_team_card),
            TAB_LINKS to findViewById(R.id.m_links_card), TAB_CLIPS to findViewById(R.id.m_clips_card),
            TAB_SHELF to findViewById(R.id.m_shelf_card), TAB_SETTINGS to findViewById(R.id.m_settings_card),
        )
        campList = findViewById(R.id.m_c_list)
        campEmpty = findViewById(R.id.m_c_empty)
        campCounter = findViewById(R.id.m_c_counter)
        campMonth = findViewById(R.id.m_c_month)
        campIncentive = findViewById(R.id.m_c_incentive)
        campFilters = mapOf("all" to findViewById(R.id.m_cf_all), "pipeline" to findViewById(R.id.m_cf_pipeline), "pending" to findViewById(R.id.m_cf_pending))
        campFilters.forEach { (key, view) -> view.setOnClickListener { campFilter = key; campOpen = null; renderCampaigns() } }
        findViewById<View>(R.id.m_c_sheet).setOnClickListener { openSheet() }
        setupAddForm()
        linkList = findViewById(R.id.m_link_list)
        linkEmpty = findViewById(R.id.m_link_empty)
        linkName = findViewById(R.id.m_link_name)
        linkUrl = findViewById(R.id.m_link_url)
        findViewById<View>(R.id.m_link_add).setOnClickListener { addLink() }
        lastSyncedText = findViewById(R.id.m_last_synced)
        findViewById<View>(R.id.m_refresh_all).setOnClickListener { refreshEverything() }
        savedInstanceState?.let {
            invoiceRow = it.getString("invoiceRow")
            invoiceCreator = it.getString("invoiceCreator") ?: ""
            campOpen = it.getString("campOpen")
        }
        filters = mapOf("recent" to findViewById(R.id.m_f_recent), "templates" to findViewById(R.id.m_f_templates), "links" to findViewById(R.id.m_f_links))
        clipList = findViewById(R.id.m_clip_list)
        clipEmpty = findViewById(R.id.m_clip_empty)
        shelfList = findViewById(R.id.m_shelf_list)
        shelfEmpty = findViewById(R.id.m_shelf_empty)
        shelfStatus = findViewById(R.id.m_shelf_status)
        filters.forEach { (key, view) -> view.setOnClickListener { filter = key; renderClips() } }
        findViewById<View>(R.id.m_paste_save).setOnClickListener { pasteAndSave() }
        findViewById<View>(R.id.m_upload).setOnClickListener { pickFile() }

        // Top bar
        findViewById<View>(R.id.m_logo).setOnClickListener { openDrawer() }
        findViewById<View>(R.id.m_sync).setOnClickListener { refreshEverything() }
        findViewById<View>(R.id.m_poke_badge).setOnClickListener { selectTab(TAB_TEAM, refresh = true) }
        findViewById<View>(R.id.m_update_btn).setOnClickListener { store.config.androidDownloadUrl.let { u -> ShelfFiles.openLink(this, u)?.let { toast(it) } } }
        findViewById<View>(R.id.m_update_close).setOnClickListener { store.dismissedUpdate = store.config.latestAndroidVersion; renderTop() }
        scrim.setOnClickListener { closeDrawer() }

        // Home
        findViewById<View>(R.id.m_add).setOnClickListener { startActivity(Intent(this, QuickAddActivity::class.java)) }
        findViewById<View>(R.id.m_inc_card).setOnClickListener { selectTab(TAB_CAMPAIGNS, refresh = true) }
        findViewById<View>(R.id.m_inc_sheet).setOnClickListener { openSheet() }
        findViewById<View>(R.id.m_cal_allow).setOnClickListener { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQ_CAL) }

        // Drawer
        findViewById<View>(R.id.m_d_dp).setOnClickListener { pickPicture() }
        findViewById<View>(R.id.m_d_dp_edit).setOnClickListener { pickPicture() }
        findViewById<View>(R.id.m_d_avail_btn).setOnClickListener { toggleAvailability() }
        findViewById<View>(R.id.m_d_cover_btn).setOnClickListener { pickCovering() }
        findViewById<View>(R.id.m_d_inc).setOnClickListener { closeDrawer(); selectTab(TAB_CAMPAIGNS, refresh = true) }

        // Team
        findViewById<View>(R.id.m_pokes_clear_all).setOnClickListener {
            store.teamStatus?.incoming?.forEach { p -> Sync.clearPoke(this, p.pokeId, p.otherId) }
        }

        // Settings
        var secretShown = false
        findViewById<TextView>(R.id.m_show).setOnClickListener { v ->
            secretShown = !secretShown
            secret.inputType = InputType.TYPE_CLASS_TEXT or
                if (secretShown) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            secret.setSelection(secret.text.length)
            (v as TextView).text = if (secretShown) "Hide" else "Show"
        }
        findViewById<View>(R.id.m_test).setOnClickListener { test() }
        findViewById<View>(R.id.m_save).setOnClickListener { save() }
        findViewById<View>(R.id.m_pin).setOnClickListener { pinWidget() }
        findViewById<View>(R.id.m_set_sync).setOnClickListener { refreshEverything() }
        findViewById<View>(R.id.m_signout).setOnClickListener { confirmSignOut() }
        findViewById<View>(R.id.m_set_push_btn).setOnClickListener { askNotifications(force = true) }
        findViewById<View>(R.id.m_team_url_save).setOnClickListener { saveTeamUrl() }
        val adv = findViewById<View>(R.id.m_adv)
        findViewById<TextView>(R.id.m_adv_toggle).setOnClickListener { v ->
            val open = adv.visibility != View.VISIBLE
            adv.visibility = if (open) View.VISIBLE else View.GONE
            (v as TextView).text = if (open) "Advanced (admin) ▾" else "Advanced (admin) ▸"
        }

        buildNav()
        Branding.hideMissing(findViewById(R.id.m_frame))
        applyTheme()
        selectTab(intent?.getStringExtra(EXTRA_TAB) ?: store.tab, refresh = false)
        Session.registerPush(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { closeDrawer(); selectTab(it, refresh = true) }
    }

    override fun onResume() {
        super.onResume()
        if (!store.signedIn) { goToLogin(); return }
        store.prefsRegister(prefsListener)
        render()
        CovelitWidget.autoRefresh(this)
        if (tab == TAB_CLIPS) Sync.refreshClips(this)
        if (tab == TAB_SHELF) Sync.refreshShelf(this)
        if (tab == TAB_LINKS) Sync.refreshLinks(this)
        if (tab == TAB_CAMPAIGNS || System.currentTimeMillis() - store.dashSynced > 5 * 60_000) Sync.refreshCampaigns(this)
        startPolling()
        askNotifications(force = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("invoiceRow", invoiceRow)
        outState.putString("invoiceCreator", invoiceCreator)
        outState.putString("campOpen", campOpen)
    }

    override fun onPause() {
        super.onPause()
        if (::store.isInitialized) store.prefsUnregister(prefsListener)
        pollJob?.cancel()
        // Send any poke still waiting for its debounce.
        pokeSend.values.toList().forEach { main.removeCallbacks(it); it.run() }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    @Deprecated("Activity back handling")
    override fun onBackPressed() {
        when {
            drawerOpen -> closeDrawer()
            tab != TAB_HOME -> selectTab(TAB_HOME, refresh = false)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    /** Team status and your own To-Do every 15 seconds while the app is open (the PC pill does the same). */
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                TeamSync.poll(applicationContext)
                delay(POLL_MS)
            }
        }
    }

    private fun applyTheme() {
        theme = CovelitTheme.of(store.theme)
        theme.apply(this, findViewById(R.id.m_frame))
        drawer.background = theme.background(this)
    }

    // ---------- Screens & drawer ----------

    private fun selectTab(key: String, refresh: Boolean) {
        val next = if (key in TABS.map { it.first }) key else TAB_HOME
        if (tab == TAB_CAMPAIGNS && next != TAB_CAMPAIGNS) { campOpen = null; campSignature = ""; showAddForm(false) }
        tab = next
        store.tab = tab
        cards.forEach { (k, v) -> v.visibility = if (k == tab || (tab == TAB_HOME && k.startsWith("home_"))) View.VISIBLE else View.GONE }
        findViewById<TextView>(R.id.m_screen_title).apply {
            visibility = if (tab == TAB_HOME) View.GONE else View.VISIBLE
            text = TABS.firstOrNull { it.first == tab }?.second ?: ""
        }
        if (refresh) {
            if (tab == TAB_CLIPS) Sync.refreshClips(this)
            if (tab == TAB_SHELF) Sync.refreshShelf(this)
            if (tab == TAB_LINKS) Sync.refreshLinks(this)
            if (tab == TAB_CAMPAIGNS) Sync.refreshCampaigns(this)
            if (tab == TAB_TEAM) Sync.refreshTeam(this)
        }
        scroll.scrollTo(0, 0)
        render()
    }

    private fun buildNav() {
        val nav = findViewById<LinearLayout>(R.id.m_d_nav)
        nav.removeAllViews()
        TABS.forEach { (key, name, icon) ->
            val row = TextView(this).apply {
                text = name
                tag = "nav:$key"
                textSize = 15f
                setTextColor(getColor(R.color.text))
                gravity = Gravity.CENTER_VERTICAL
                compoundDrawablePadding = (16 * dp).toInt()
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
                setOnClickListener { closeDrawer(); selectTab(key, refresh = true) }
            }
            nav.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * dp).toInt()))
        }
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        renderDrawer()
        // Start off-screen (the menu is laid out even while hidden, so its width is known).
        drawer.translationX = -maxOf(drawer.width.toFloat(), 304 * dp)
        drawer.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        drawer.animate().translationX(0f).setDuration(220).start()
        scrim.animate().alpha(1f).setDuration(220).start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        drawer.animate().translationX(-drawer.width.toFloat()).setDuration(200).withEndAction { drawer.visibility = View.INVISIBLE }.start()
        scrim.animate().alpha(0f).setDuration(200).withEndAction { scrim.visibility = View.GONE }.start()
    }

    /** Swipe right from the left edge opens the menu; swipe left closes it. */
    private val swipe by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                if (abs(dx) < 60 * dp || abs(dx) < abs(e2.y - start.y) * 1.5f || dragging) return false
                if (dx > 0 && !drawerOpen && start.x < 28 * dp) { openDrawer(); return true }
                if (dx < 0 && drawerOpen) { closeDrawer(); return true }
                return false
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::store.isInitialized && store.signedIn) swipe.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // ---------- Render ----------

    private fun scheduleRender() {
        if (renderQueued) return
        renderQueued = true
        main.post { renderQueued = false; render() }
    }

    private fun render() {
        if (isFinishing || !::bar.isInitialized || !store.signedIn) return
        renderTop()
        if (drawerOpen) renderDrawer()
        when (tab) {
            TAB_HOME -> { renderTodos(); renderCalendar(); renderIncentive() }
            TAB_CAMPAIGNS -> renderCampaigns()
            TAB_TEAM -> renderTeam()
            TAB_LINKS -> renderLinks()
            TAB_CLIPS -> renderClips()
            TAB_SHELF -> renderShelf()
            TAB_SETTINGS -> renderSettings()
        }
        renderFooter()
        theme.tint(findViewById(R.id.m_frame))
    }

    private fun renderTop() {
        val me = store.employee ?: return
        val hello = SpannableStringBuilder("Hello, ")
        hello.setSpan(ForegroundColorSpan(getColor(R.color.text_muted)), 0, hello.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val start = hello.length
        hello.append(me.firstName)
        hello.setSpan(ForegroundColorSpan(theme.accent), start, hello.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        hello.setSpan(StyleSpan(Typeface.BOLD), start, hello.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        findViewById<TextView>(R.id.m_hello).text = hello

        // Incoming pokes: the strongest one's face with its colour ring, and a count.
        val incoming = store.teamStatus?.incoming.orEmpty().sortedByDescending { it.level }
        val badge = findViewById<View>(R.id.m_poke_badge)
        badge.visibility = if (incoming.isEmpty()) View.GONE else View.VISIBLE
        incoming.firstOrNull()?.let { p ->
            val signature = incoming.joinToString { "${it.otherId}:${it.level}:${it.otherDpUrl}" }
            if (signature != pokeStackSignature) {
                pokeStackSignature = signature
                findViewById<ImageView>(R.id.m_poke_stack).setImageBitmap(
                    PokeStack.bitmap(this, incoming, (40 * dp).toInt()) { pokeStackSignature = ""; renderTop() })
            }
            findViewById<TextView>(R.id.m_poke_count).apply {
                visibility = if (incoming.size > 4) View.VISIBLE else View.GONE
                text = "+${incoming.size - 4}"
            }
            badge.contentDescription = if (incoming.size == 1) "${p.otherName} poked you. Open Team"
            else "${incoming.size} pokes for you, ${p.otherName}'s is the strongest. Open Team"
        }

        // Update banner
        val cfg = store.config
        val show = cfg.latestAndroidVersion.isNotBlank() && cfg.androidDownloadUrl.startsWith("https://") &&
            AppConfig.isNewer(cfg.latestAndroidVersion, BuildConfig.VERSION_NAME) && store.dismissedUpdate != cfg.latestAndroidVersion
        findViewById<View>(R.id.m_update_banner).visibility = if (show) View.VISIBLE else View.GONE
        if (show) findViewById<TextView>(R.id.m_update_text).text = "Covelit ${cfg.latestAndroidVersion} is ready (you have ${BuildConfig.VERSION_NAME})"
    }

    private fun renderDrawer() {
        val me = store.employee ?: return
        val mine = store.teamStatus?.me
        findViewById<AvatarView>(R.id.m_d_dp).apply {
            tint = theme.accent
            ringColor = if (mine?.away == true) 0xFFFF9F0A.toInt() else 0xFF30D158.toInt()
            bind(me.employeeId, me.dpUrl, me.name)
        }
        findViewById<TextView>(R.id.m_d_name).text = me.name.ifBlank { me.email }
        findViewById<TextView>(R.id.m_d_designation).apply { text = me.designation; visibility = if (me.designation.isBlank()) View.GONE else View.VISIBLE }

        val copy = findViewById<LinearLayout>(R.id.m_d_copy)
        copy.removeAllViews()
        listOf("Business" to me.businessEmail, "Personal" to me.personalEmail, "Phone" to me.phone)
            .filter { it.second.isNotBlank() }
            .forEach { (what, value) -> copy.addView(copyRow(what, value)) }

        val away = mine?.away == true
        findViewById<View>(R.id.m_d_avail_dot).backgroundTintList = ColorStateList.valueOf(if (away) 0xFFFF9F0A.toInt() else 0xFF30D158.toInt())
        findViewById<TextView>(R.id.m_d_avail_label).text = if (mine == null) "Checking…" else if (away) "Away" else "Available"
        findViewById<TextView>(R.id.m_d_avail_btn).text = if (away) "Set Available" else "Set Away"
        findViewById<TextView>(R.id.m_d_cover_btn).apply {
            visibility = if (away) View.VISIBLE else View.GONE
            text = "Covered by: " + (mine?.coveredByName?.ifBlank { null } ?: "No one") + " ▾"
        }

        val sum = store.campaignData?.summary ?: store.summary
        findViewById<TextView>(R.id.m_d_inc_amount).text = sum?.let { "₹" + rupees(it.incentive) + " incentive" } ?: "Incentive Tracker"
        findViewById<TextView>(R.id.m_d_inc_counter).text = sum?.let { "${it.counter} delivered" + (monthName(it.currentMonth)?.let { m -> " · $m" } ?: "") } ?: "Open Campaigns"

        val pokes = store.teamStatus?.incoming?.size ?: 0
        val nav = findViewById<LinearLayout>(R.id.m_d_nav)
        for (i in 0 until nav.childCount) {
            val v = nav.getChildAt(i) as TextView
            val key = (v.tag as String).removePrefix("nav:")
            v.background = if (key == tab) getDrawable(R.drawable.nav_on) else null
            v.backgroundTintList = if (key == tab && theme.key != "copper") ColorStateList.valueOf(theme.accentSoft) else null
            val name = TABS.first { it.first == key }.second
            v.text = if (key == TAB_TEAM && pokes > 0) "$name  ·  $pokes" else name
        }
    }

    private fun copyRow(what: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.row_ripple)
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            contentDescription = "Copy $what: $value"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Covelit", value))
                toast("$what copied")
            }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = what; textSize = 11f; setTextColor(getColor(R.color.text_faint)) })
        texts.addView(TextView(this).apply { text = value; textSize = 13.5f; setTextColor(getColor(R.color.text)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ImageView(this).apply { setImageResource(R.drawable.ic_copy); setPadding((9 * dp).toInt(), (9 * dp).toInt(), (9 * dp).toInt(), (9 * dp).toInt()) },
            LinearLayout.LayoutParams((38 * dp).toInt(), (38 * dp).toInt()))
        return row
    }

    // ---------- Home: To-Do with drag to reorder ----------

    private fun renderTodos() {
        if (dragging) return
        val todos = Todo.sorted(store.todos)
        val counts = PriorityCounts.of(todos)
        bar.counts = counts
        when {
            store.syncing -> { label.text = getString(R.string.syncing); label.setTextColor(getColor(R.color.text_muted)) }
            store.lastError.isNotEmpty() -> { label.text = store.lastError; label.setTextColor(getColor(R.color.warn)) }
            else -> { label.text = counts.label(); label.setTextColor(getColor(R.color.text_muted)) }
        }
        synced.text = when {
            !store.isConfigured -> "On this phone"
            store.lastSynced > 0 -> "Synced " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(store.lastSynced))
            else -> ""
        }
        list.removeAllViews()
        val inflater = LayoutInflater.from(this)
        todos.forEach { t -> list.addView(row(inflater, t)) }
        empty.text = getString(R.string.all_clear)
        empty.visibility = if (todos.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun row(inflater: LayoutInflater, t: Todo): View {
        val v = inflater.inflate(R.layout.item_task, list, false)
        v.tag = t.id
        val check = v.findViewById<ImageView>(R.id.t_check)
        val text = v.findViewById<TextView>(R.id.t_text)
        val badge = v.findViewById<TextView>(R.id.t_badge)
        val handle = v.findViewById<View>(R.id.t_drag)

        text.text = t.text
        text.alpha = if (t.completed) 0.45f else 1f
        text.paintFlags = if (t.completed) text.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        else text.paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
        check.setImageResource(if (t.completed) R.drawable.ic_check_circle else R.drawable.ic_circle)
        check.contentDescription = if (t.completed) "Mark not done" else getString(R.string.mark_done, t.text)
        badge.text = t.priority.label
        badge.backgroundTintList = ColorStateList.valueOf(BarRenderer.color(t.priority))
        badge.alpha = if (t.completed) 0.45f else 1f
        badge.contentDescription = "${t.priority.label} priority. Tap to change"

        val pending = t.id.startsWith("local-")
        v.alpha = if (pending) 0.6f else 1f
        handle.visibility = if (pending || t.completed) View.INVISIBLE else View.VISIBLE
        if (!pending) {
            check.setOnClickListener { Sync.toggle(this, t.id) }
            badge.setOnClickListener { Sync.cycle(this, t.id) }
            v.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete this task?")
                    .setMessage(t.text)
                    .setPositiveButton("Delete") { _, _ -> Sync.delete(this, t.id) }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            if (!t.completed) attachDrag(handle, v)
        }
        return v
    }

    /** Touch and move the ≡ handle: the row follows your finger, the others make room, and the new order is saved. */
    private fun attachDrag(handle: View, row: View) {
        var startY = 0f
        var startScroll = 0
        var rows: List<View> = emptyList()
        var from = 0
        var to = 0
        val step = { (row.height + 6 * dp) }
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    rows = (0 until list.childCount).map { list.getChildAt(it) }.filter { r -> r.findViewById<View>(R.id.t_drag)?.visibility == View.VISIBLE }
                    from = rows.indexOf(row)
                    if (from < 0) return@setOnTouchListener false
                    to = from
                    dragging = true
                    startY = e.rawY
                    startScroll = scroll.scrollY
                    scroll.requestDisallowInterceptTouchEvent(true)
                    row.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).start()
                    row.elevation = 10 * dp
                    row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    // Scroll when you reach the top or bottom edge.
                    val loc = IntArray(2).also { scroll.getLocationOnScreen(it) }
                    val edge = 56 * dp
                    if (e.rawY < loc[1] + edge) scroll.scrollBy(0, -(14 * dp).toInt())
                    else if (e.rawY > loc[1] + scroll.height - edge) scroll.scrollBy(0, (14 * dp).toInt())
                    val dy = e.rawY - startY + (scroll.scrollY - startScroll)
                    val minDy = rows.first().top - row.top.toFloat()
                    val maxDy = rows.last().top - row.top.toFloat()
                    row.translationY = dy.coerceIn(minDy, maxDy)
                    val center = row.top + row.translationY + row.height / 2f
                    var target = from
                    rows.forEachIndexed { i, r -> if (i != from && center > r.top + r.height / 2f && i > from) target = maxOf(target, i) }
                    rows.forEachIndexed { i, r -> if (i != from && center < r.top + r.height / 2f && i < from) target = minOf(target, i) }
                    if (target != to) {
                        to = target
                        rows.forEachIndexed { i, r ->
                            if (r === row) return@forEachIndexed
                            val shift = when {
                                to > from && i in (from + 1)..to -> -step()
                                to < from && i in to until from -> step()
                                else -> 0f
                            }
                            r.animate().translationY(shift).setDuration(140).start()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    row.elevation = 0f
                    row.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    rows.forEach { it.animate().cancel(); it.translationY = 0f }
                    if (to != from && e.actionMasked == MotionEvent.ACTION_UP) dropTodo(rows.map { it.tag as String }, from, to)
                    else render()
                    true
                }
                else -> false
            }
        }
    }

    /** The moved task takes a key between its new neighbours, so only one change goes to sync. */
    private fun dropTodo(ids: List<String>, from: Int, to: Int) {
        val byId = store.todos.associateBy { it.id }
        val order = ids.toMutableList()
        val moved = order.removeAt(from)
        order.add(to, moved)
        val prev = order.getOrNull(to - 1)?.let { byId[it]?.sortKey }
        val next = order.getOrNull(to + 1)?.let { byId[it]?.sortKey }
        val key = when {
            prev != null && next != null && next - prev > 1e-6 -> (prev + next) / 2
            prev == null && next != null -> next - 1024
            next == null && prev != null -> prev + 1024
            else -> null
        }
        if (key != null) Sync.reorder(this, moved, key)
        else order.forEachIndexed { i, id -> Sync.reorder(this, id, (i + 1) * 1024.0) } // keys collided: renumber once
        render()
    }

    // ---------- Home: Calendar & Meets ----------

    private fun renderCalendar() {
        val calList = findViewById<LinearLayout>(R.id.m_cal_list)
        val calEmpty = findViewById<TextView>(R.id.m_cal_empty)
        val allow = findViewById<View>(R.id.m_cal_allow)
        calList.removeAllViews()
        val canRead = Meetings.allowed(this)
        allow.visibility = if (canRead) View.GONE else View.VISIBLE
        // The calendar is read off the main thread, at most once a minute.
        if (canRead && System.currentTimeMillis() - meetingsAt > 60_000) {
            meetingsAt = System.currentTimeMillis()
            scope.launch {
                meetingsCache = withContext(Dispatchers.IO) { Meetings.upcoming(applicationContext) }
                meetingsLoaded = true
                if (tab == TAB_HOME) renderCalendar()
            }
        }
        val meetings = if (canRead) meetingsCache else emptyList()
        val fallback = if (meetings.isEmpty()) store.nextEvent?.takeIf { it.end > System.currentTimeMillis() } else null
        val inflater = LayoutInflater.from(this)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        val shown = meetings.ifEmpty { fallback?.let { listOf(Meeting(it.title, it.start, it.end, false, "", null)) } ?: emptyList() }
        shown.forEach { m ->
            val v = inflater.inflate(R.layout.item_event, calList, false)
            val now = System.currentTimeMillis()
            v.findViewById<TextView>(R.id.e_time).text = when {
                m.allDay -> "All day"
                m.start <= now -> "Now"
                else -> time.format(Date(m.start))
            }
            v.findViewById<TextView>(R.id.e_title).text = m.title
            val day = if (isToday(m.start)) "Today" else java.text.SimpleDateFormat("EEE", Locale.getDefault()).format(Date(m.start))
            v.findViewById<TextView>(R.id.e_meta).text = listOf(day + if (!m.allDay) " · until " + time.format(Date(m.end)) else "", m.where.take(60))
                .filter { it.isNotBlank() }.joinToString(" · ")
            v.findViewById<View>(R.id.e_join).apply {
                visibility = if (m.joinUrl != null) View.VISIBLE else View.GONE
                setOnClickListener { m.joinUrl?.let { u -> ShelfFiles.openLink(this@MainActivity, u)?.let { toast(it) } } }
            }
            calList.addView(v)
        }
        calEmpty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        calEmpty.text = if (canRead && !meetingsLoaded) "Checking your calendar…" else if (canRead) "No more meetings today or tomorrow." else "See today's meetings and join Google Meet in one tap."
    }

    private fun isToday(millis: Long): Boolean {
        val a = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return a == java.time.LocalDate.now()
    }

    // ---------- Home: Incentive Tracker ----------

    private fun renderIncentive() {
        val sum = store.campaignData?.summary ?: store.summary
        findViewById<TextView>(R.id.m_inc_amount).text = sum?.let { "₹" + rupees(it.incentive) } ?: "–"
        findViewById<TextView>(R.id.m_inc_counter).text = when {
            sum != null -> "${sum.counter} delivered" + (monthName(sum.currentMonth)?.let { " · $it" } ?: "") +
                if (sum.accountsPending > 0) " · ${sum.accountsPending} accounts pending" else ""
            store.campaignsError.isNotEmpty() -> store.campaignsError
            else -> "Loading your campaigns…"
        }
    }

    private fun isoAgo(iso: String): String? {
        val t = try { java.time.Instant.parse(iso).toEpochMilli() } catch (e: Exception) { return null }
        return agoLong(t)
    }

    private fun rupees(n: Int) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN")).format(n)

    // ---------- Team ----------

    private fun shownPoke(id: String, status: TeamStatus): Int {
        pokeDraft[id]?.let { (level, at) -> if (System.currentTimeMillis() - at < 8_000) return level else pokeDraft.remove(id) }
        return status.outgoingTo(id)
    }

    private fun renderTeam() {
        val status = store.teamStatus
        val teamList = findViewById<LinearLayout>(R.id.m_team_list)
        val teamEmpty = findViewById<TextView>(R.id.m_team_empty)
        teamList.removeAllViews()
        val inflater = LayoutInflater.from(this)

        // Pokes for you
        val incoming = status?.incoming.orEmpty().sortedByDescending { it.level }
        findViewById<View>(R.id.m_pokes_card).visibility = if (incoming.isEmpty()) View.GONE else View.VISIBLE
        val pokesList = findViewById<LinearLayout>(R.id.m_pokes_list)
        pokesList.removeAllViews()
        incoming.forEach { p ->
            val v = inflater.inflate(R.layout.item_teammate, pokesList, false)
            v.findViewById<AvatarView>(R.id.tm_dp).apply { ringColor = TeamStatus.levelColor(p.level); bind(p.otherId, p.otherDpUrl, p.otherName) }
            v.findViewById<TextView>(R.id.tm_name).text = "${p.otherName.ifBlank { "A teammate" }} poked you"
            v.findViewById<TextView>(R.id.tm_designation).text = "${TeamStatus.levelName(p.level)} priority" +
                (isoAgo(p.updatedAt)?.let { " · $it" } ?: "")
            v.findViewById<View>(R.id.tm_dot).backgroundTintList = ColorStateList.valueOf(TeamStatus.levelColor(p.level))
            v.findViewById<TextView>(R.id.tm_status).text = status?.team?.firstOrNull { it.employeeId == p.otherId }?.statusText ?: ""
            v.findViewById<View>(R.id.tm_poke).visibility = View.GONE
            v.findViewById<TextView>(R.id.tm_clear).apply {
                visibility = View.VISIBLE
                text = "Clear"
                setBackgroundResource(R.drawable.btn_secondary)
                setOnClickListener { Sync.clearPoke(this@MainActivity, p.pokeId, p.otherId) }
            }
            pokesList.addView(v)
        }

        // Teammates
        val others = status?.others.orEmpty().sortedWith(compareBy({ it.away }, { it.name.lowercase() }))
        others.forEach { m ->
            val v = inflater.inflate(R.layout.item_teammate, teamList, false)
            val poke = status!!.incomingFrom(m.employeeId)
            v.findViewById<AvatarView>(R.id.tm_dp).apply {
                ringColor = poke?.let { TeamStatus.levelColor(it.level) } ?: 0
                bind(m.employeeId, m.dpUrl, m.name)
            }
            v.findViewById<TextView>(R.id.tm_name).text = m.name
            v.findViewById<TextView>(R.id.tm_designation).apply { text = m.designation; visibility = if (m.designation.isBlank()) View.GONE else View.VISIBLE }
            v.findViewById<View>(R.id.tm_dot).backgroundTintList = ColorStateList.valueOf(if (m.away) 0xFFFF9F0A.toInt() else 0xFF30D158.toInt())
            v.findViewById<TextView>(R.id.tm_status).text = m.statusText
            val btn = v.findViewById<TextView>(R.id.tm_poke)
            stylePoke(btn, shownPoke(m.employeeId, status), m.name)
            btn.setOnClickListener { tapPoke(btn, m) }
            v.findViewById<TextView>(R.id.tm_clear).apply {
                visibility = if (poke != null) View.VISIBLE else View.GONE
                setOnClickListener { Sync.clearPoke(this@MainActivity, poke!!.pokeId, m.employeeId) }
            }
            teamList.addView(v)
        }
        teamEmpty.visibility = if (others.isEmpty()) View.VISIBLE else View.GONE
        teamEmpty.text = when {
            status == null && store.teamError.isNotEmpty() -> store.teamError
            status == null -> "Loading your team…"
            else -> "No teammates yet. Your admin adds them in the Team Directory."
        }
    }

    private fun stylePoke(btn: TextView, level: Int, name: String) {
        btn.text = TeamStatus.levelName(level)
        btn.backgroundTintList = ColorStateList.valueOf(if (level == 0) 0x24FFFFFF else TeamStatus.levelColor(level))
        btn.setTextColor(if (level == 0) getColor(R.color.text) else 0xFF140A05.toInt())
        btn.contentDescription = if (level == 0) "Poke $name" else "${TeamStatus.levelName(level)} poke to $name. Tap to change"
    }

    /** Low → Mid → High → off. Only the level you stop on is sent, about a second after the last tap. */
    private fun tapPoke(btn: TextView, m: Teammate) {
        val status = store.teamStatus ?: return
        val next = (shownPoke(m.employeeId, status) + 1) % 4
        pokeDraft[m.employeeId] = next to System.currentTimeMillis()
        stylePoke(btn, next, m.name)
        btn.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        pokeSend.remove(m.employeeId)?.let { main.removeCallbacks(it) }
        val send = Runnable {
            pokeSend.remove(m.employeeId)
            pokeDraft[m.employeeId] = next to System.currentTimeMillis()
            store.teamStatusJson = TeamSync.withOutgoing(store.teamStatusJson, m.employeeId, next)
            Sync.setPoke(this, m.employeeId, next)
        }
        pokeSend[m.employeeId] = send
        main.postDelayed(send, POKE_DEBOUNCE_MS)
    }

    // ---------- Availability (drawer) ----------

    private fun toggleAvailability() {
        val me = store.teamStatus?.me ?: run { toast("Checking your status… try again in a moment"); Sync.refreshTeam(this); return }
        val next = if (me.away) "Available" else "Away"
        Sync.setAvailability(this, next, if (next == "Away") me.coveredBy else "")
        if (next == "Away" && me.coveredBy.isBlank()) pickCovering()
    }

    private fun pickCovering() {
        val status = store.teamStatus ?: return
        val me = status.me ?: return
        val people = status.others
        val names = people.map { it.name } + "No one"
        val current = people.indexOfFirst { it.employeeId == me.coveredBy }.let { if (it < 0) names.size - 1 else it }
        AlertDialog.Builder(this)
            .setTitle("Who covers for you?")
            .setSingleChoiceItems(names.toTypedArray(), current) { d, which ->
                d.dismiss()
                Sync.setAvailability(this, "Away", people.getOrNull(which)?.employeeId ?: "")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- DP ----------

    private fun pickPicture() {
        val pick = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try {
            startActivityForResult(pick, REQ_DP)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No photo picker on this phone")
        }
    }

    // ---------- Settings ----------

    private fun renderSettings() {
        val me = store.employee
        findViewById<TextView>(R.id.m_set_account).text = "Signed in as ${me?.name ?: ""} · ${me?.email ?: ""}\n" +
            (if (store.isConfigured) "Personal sync is on: To-Do, Clips, Shelf and Links use your own Google Drive."
            else "To-Do, Clips and Links are kept on this phone. Add personal sync under Advanced to share them with your PC.")
        val pushReady = Push.available(this)
        val allowed = Notifications.allowed(this)
        findViewById<TextView>(R.id.m_set_push).text = when {
            !pushReady -> "Poke alerts need a build with Firebase (google-services.json). Pokes still show in Team."
            !allowed -> "Poke alerts are off for this phone."
            store.fcmSent.isNotBlank() -> "Poke alerts are on. Low is silent, Mid rings, High pops up. While you're Away, they arrive quietly."
            else -> "Turning on poke alerts…"
        }
        findViewById<View>(R.id.m_set_push_btn).visibility = if (pushReady && !allowed) View.VISIBLE else View.GONE

        val themes = findViewById<LinearLayout>(R.id.m_theme_list)
        themes.removeAllViews()
        CovelitTheme.ALL.forEach { t ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.row_ripple)
                setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
                setOnClickListener { store.theme = t.key }
            }
            row.addView(View(this).apply {
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(t.top, t.bottom)).apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setStroke((2 * dp).toInt(), t.accent)
                }
            }, LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()))
            row.addView(TextView(this).apply {
                text = t.name
                textSize = 14.5f
                setTextColor(getColor(R.color.text))
                setPadding((12 * dp).toInt(), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (t.key == theme.key) row.addView(ImageView(this).apply { setImageResource(R.drawable.ic_check_circle); imageTintList = ColorStateList.valueOf(t.accent) },
                LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
            themes.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (46 * dp).toInt()))
        }
    }

    private fun saveTeamUrl() {
        val field = findViewById<EditText>(R.id.m_team_url)
        val u = field.text.toString().trim()
        if (u.isNotEmpty()) CovelitApi.checkUrl(u)?.let { toast(it); return }
        store.teamUrlOverride = u
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        toast(if (u.isEmpty()) "Using the built-in team URL" else "Team URL saved")
        Sync.refreshAll(this)
    }

    private fun askNotifications(force: Boolean) {
        if (Build.VERSION.SDK_INT < 33) {
            if (force) startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val askedBefore = store.askedNotifications
        if (askedBefore && !force) return
        store.askedNotifications = true
        if (force && askedBefore && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            // Android won't ask twice after "Don't allow": open the app's notification settings instead.
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
                return
            } catch (_: Exception) { }
        }
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) Session.registerPush(this)
        if (requestCode == REQ_CAL) meetingsAt = 0L
        render()
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out of Covelit?")
            .setMessage("This removes your sign-in and this phone's copy of your campaigns, team and lists. Pokes stop coming to this phone.")
            .setPositiveButton("Sign out") { _, _ ->
                scope.launch {
                    // Tell the script to stop pushing to this phone (best effort, a few seconds at most).
                    withTimeoutOrNull(5_000) {
                        try { CovelitApi.session(store.teamUrl, store.token, "registerFcmToken", mapOf("fcmToken" to "")) } catch (_: Exception) { }
                    }
                    Session.signOut(this@MainActivity, wipe = true, message = "You're signed out.", deactivated = false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Footer ----------

    private fun renderFooter() {
        val last = maxOf(store.lastSynced, store.dashSynced)
        lastSyncedText.text = when {
            store.syncing -> getString(R.string.syncing)
            last > 0 -> "Synced " + agoLong(last)
            else -> "Not synced yet"
        }
    }

    private fun refreshEverything() {
        Sync.refreshAll(this)
        if (tab == TAB_CLIPS) Sync.refreshClips(this)
        if (tab == TAB_SHELF) Sync.refreshShelf(this)
        scope.launch { TeamSync.poll(applicationContext) }
        toast("Syncing…")
    }

    // ---------- Campaigns ----------

    private fun setupAddForm() {
        findViewById<View>(R.id.m_c_add).setOnClickListener { showAddForm(findViewById<View>(R.id.m_ca_form).visibility != View.VISIBLE) }
        findViewById<View>(R.id.m_ca_cancel).setOnClickListener { showAddForm(false) }
        findViewById<View>(R.id.m_ca_save).setOnClickListener { addCampaign() }
        findViewById<TextView>(R.id.m_ca_platform).setOnClickListener { v ->
            val options = arrayOf("IG", "YT", "X", "Snap", "Other")
            AlertDialog.Builder(this).setTitle("Platform").setItems(options) { _, i -> addPlatform = options[i]; (v as TextView).text = "${options[i]} ▾" }.show()
        }
        mapOf(R.id.m_ca_paid to "Paid", R.id.m_ca_barter to "Barter", R.id.m_ca_foc to "FOC").forEach { (id, deal) ->
            findViewById<View>(id).setOnClickListener { addDeal = deal; renderAddDeal() }
        }
        renderAddDeal()
    }

    private fun renderAddDeal() {
        mapOf(R.id.m_ca_paid to "Paid", R.id.m_ca_barter to "Barter", R.id.m_ca_foc to "FOC").forEach { (id, deal) ->
            findViewById<View>(id).setBackgroundResource(if (deal == addDeal) R.drawable.chip_on else R.drawable.chip_off)
        }
        findViewById<View>(R.id.m_ca_amount).visibility = if (addDeal == "Paid") View.VISIBLE else View.GONE
        findViewById<View>(R.id.m_ca_note).visibility = if (addDeal == "Paid") View.GONE else View.VISIBLE
    }

    private fun showAddForm(open: Boolean) {
        val form = findViewById<View>(R.id.m_ca_form)
        form.visibility = if (open) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.m_c_add).text = if (open) "Close" else "+ Add campaign"
        if (open) findViewById<EditText>(R.id.m_ca_campaign).requestFocus()
        else (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(form.windowToken, 0)
    }

    private fun addCampaign() {
        val campaign = findViewById<EditText>(R.id.m_ca_campaign).text.toString().trim()
        val name = findViewById<EditText>(R.id.m_ca_name).text.toString().trim()
        var profile = findViewById<EditText>(R.id.m_ca_profile).text.toString().trim()
        val deliverable = findViewById<EditText>(R.id.m_ca_deliverable).text.toString().trim()
        val amount = findViewById<EditText>(R.id.m_ca_amount).text.toString().trim()
        if (campaign.isEmpty() && name.isEmpty()) { toast("Add a campaign name or a creator name"); return }
        if (profile.isNotEmpty() && !profile.contains("://")) profile = "https://$profile"
        if (amount.isNotEmpty() && addDeal == "Paid" && amount.replace(",", "").toDoubleOrNull()?.takeIf { it >= 0 } == null) { toast("Amount should be a number, like 15000"); return }
        val fields = JSONObject().put("campaign", campaign).put("name", name).put("deliverable", deliverable)
            .put("platform", addPlatform).put("dealType", addDeal)
        if (profile.isNotEmpty()) fields.put("profileLink", profile)
        if (addDeal == "Paid" && amount.isNotEmpty()) fields.put("amount", amount.replace(",", ""))
        Sync.campaignUpsert(this, "", fields)
        listOf(R.id.m_ca_campaign, R.id.m_ca_name, R.id.m_ca_profile, R.id.m_ca_deliverable, R.id.m_ca_amount).forEach { findViewById<EditText>(it).setText("") }
        showAddForm(false)
        toast("Adding to your Sheet…")
    }

    private fun renderCampaigns() {
        campFilters.forEach { (k, v) -> v.setBackgroundResource(if (k == campFilter) R.drawable.chip_on else R.drawable.chip_off) }
        val data = store.campaignData
        val sum = data?.summary ?: store.summary
        campCounter.text = sum?.counter ?: "– / –"
        campMonth.text = "delivered / total in pipeline" + (monthName(sum?.currentMonth ?: data?.currentMonth)?.let { " · $it" } ?: "")
        campIncentive.text = sum?.let { "₹" + rupees(it.incentive) + " incentive earned" } ?: ""
        campFilters["pending"]?.text = if ((sum?.accountsPending ?: 0) > 0) "Accounts Pending · ${sum!!.accountsPending}" else "Accounts Pending"

        // Don't redraw under a PAN you're typing, or when nothing changed.
        if (campList.findFocus() != null) return
        val signature = "${store.campaignsJson.hashCode()}|$campFilter|$campOpen|${store.campaignsError}"
        if (signature == campSignature) return
        campSignature = signature

        val rows = (data?.campaigns ?: emptyList()).filter {
            when (campFilter) {
                "pipeline" -> !it.isLive && !it.archived
                "pending" -> it.accountsPending
                else -> !it.archived
            }
        }.let { list -> if (campFilter == "all") list.sortedBy { it.isLive } else list }

        campList.removeAllViews()
        val inflater = LayoutInflater.from(this)
        rows.forEach { campList.addView(campaignRow(inflater, it, data!!)) }
        campEmpty.text = when {
            data == null && store.campaignsError.isNotEmpty() -> store.campaignsError
            data == null -> "Loading your campaigns…"
            campFilter == "pipeline" -> "Nothing in the pipeline. Everything is live."
            campFilter == "pending" -> "No accounts pending. Every paid live row has its PAN and invoice."
            else -> "No campaigns this month yet. Tap + Add campaign."
        }
        campEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun campaignRow(inflater: LayoutInflater, c: Campaign, data: CampaignData): View {
        val v = inflater.inflate(R.layout.item_campaign, campList, false)
        v.findViewById<TextView>(R.id.cp_title).text = c.title
        v.findViewById<TextView>(R.id.cp_creator).text = listOf(c.name, c.deliverable).filter { it.isNotBlank() }.joinToString(" · ")
        v.findViewById<View>(R.id.cp_dot).visibility = if (c.accountsPending) View.VISIBLE else View.GONE
        v.findViewById<View>(R.id.cp_profile).apply {
            visibility = if (c.hasProfile) View.VISIBLE else View.GONE
            setOnClickListener { ShelfFiles.openLink(this@MainActivity, c.profileLink)?.let { toast(it) } }
        }
        v.findViewById<View>(R.id.cp_live).apply {
            visibility = if (c.hasLive) View.VISIBLE else View.GONE
            setOnClickListener { ShelfFiles.openLink(this@MainActivity, c.liveLink)?.let { toast(it) } }
        }
        v.findViewById<TextView>(R.id.cp_platform).text = c.platformLabel
        v.findViewById<TextView>(R.id.cp_deal).apply {
            text = c.dealLabel
            backgroundTintList = ColorStateList.valueOf(c.dealColor)
        }
        v.findViewById<TextView>(R.id.cp_status).apply {
            text = c.statusText
            if (c.isLive) {
                backgroundTintList = ColorStateList.valueOf(0x4030D158)
                setTextColor(getColor(R.color.ok))
            }
        }

        val open = c.rowId == campOpen
        val details = v.findViewById<View>(R.id.cp_details)
        details.visibility = if (open) View.VISIBLE else View.GONE
        v.findViewById<View>(R.id.cp_head).setOnClickListener {
            campOpen = if (open) null else c.rowId
            renderCampaigns()
        }
        if (!open) return v

        v.findViewById<TextView>(R.id.cp_status_btn).apply {
            text = "Status: ${c.statusText} ▾"
            setOnClickListener { pickStatus(c) }
        }
        v.findViewById<TextView>(R.id.cp_incentive).apply {
            text = "Incentive: ${c.incentive}"
            setOnClickListener {
                text = "Saving…"
                saveCampaign(c, JSONObject().put("incentive", if (c.incentive == "Paid") "Unpaid" else "Paid"))
            }
        }
        // PAN and invoice belong to Paid rows only.
        v.findViewById<View>(R.id.cp_paper).visibility = if (c.noInvoiceNeeded) View.GONE else View.VISIBLE
        v.findViewById<TextView>(R.id.cp_noinvoice).apply {
            visibility = if (c.noInvoiceNeeded) View.VISIBLE else View.GONE
            text = if (c.dealType == "Barter" || c.dealType == "FOC") "No invoice required" else "No invoice required (set Deal Type to Paid to add PAN and invoice)"
        }
        val pan = v.findViewById<EditText>(R.id.cp_pan)
        pan.setText(c.pan)
        pan.isEnabled = !c.noInvoiceNeeded
        val savePan = {
            val value = pan.text.toString().trim().uppercase()
            if (value.isNotEmpty() && !Campaign.isValidPan(value)) toast("PAN should look like ABCDE1234F")
            else {
                pan.clearFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(pan.windowToken, 0)
                saveCampaign(c, JSONObject().put("pan", value))
            }
        }
        pan.setOnEditorActionListener { _, _, _ -> savePan(); true }
        v.findViewById<View>(R.id.cp_pan_save).setOnClickListener { savePan() }
        v.findViewById<View>(R.id.cp_upload).setOnClickListener { pickInvoice(c) }
        v.findViewById<View>(R.id.cp_reuse).setOnClickListener { reuseInvoice(c, data) }
        v.findViewById<View>(R.id.cp_invoice_open).apply {
            visibility = if (c.hasInvoice && !c.noInvoiceNeeded) View.VISIBLE else View.GONE
            setOnClickListener { ShelfFiles.openLink(this@MainActivity, c.invoice)?.let { toast(it) } }
        }
        v.findViewById<View>(R.id.cp_reminder).apply {
            visibility = if (c.accountsPending && !c.noInvoiceNeeded) View.VISIBLE else View.GONE
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Covelit", c.reminderText))
                toast("Reminder copied. Paste it to ${c.name.ifBlank { "the creator" }}")
            }
        }
        return v
    }

    private fun renderClips() {
        filters.forEach { (k, v) -> v.setBackgroundResource(if (k == filter) R.drawable.chip_on else R.drawable.chip_off) }
        val all = store.clips
        val shown = when (filter) {
            "templates" -> all.filter { it.isTemplate }
            "links" -> all.filter { it.isLink }
            else -> all
        }
        clipList.removeAllViews()
        val inflater = LayoutInflater.from(this)
        shown.take(150).forEach { clipList.addView(clipRow(inflater, it)) }
        clipEmpty.text = when {
            filter == "templates" -> "No templates yet. Save one on your PC with the page icon."
            filter == "links" -> "No links yet. Share a link to Covelit to save it here."
            else -> "Nothing here yet. Copy something, then tap Paste & Save."
        }
        clipEmpty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun clipRow(inflater: LayoutInflater, c: Clip): View {
        val v = inflater.inflate(R.layout.item_clip, clipList, false)
        val text = v.findViewById<TextView>(R.id.c_text)
        val meta = v.findViewById<TextView>(R.id.c_meta)
        val pin = v.findViewById<ImageView>(R.id.c_pin)
        val open = v.findViewById<ImageView>(R.id.c_open)

        val body = c.text.ifBlank { c.url ?: "" }
        text.text = if (c.label != null) "${c.label} · $body" else body
        val kind = when {
            c.pinned -> "Pinned"
            c.isTemplate -> "Template"
            c.isLink -> linkLabel(c.url)
            c.kind == "note" -> "Note"
            else -> "Clip"
        }
        val from = if (c.device.equals("PC", ignoreCase = true)) "PC" else "Phone"
        meta.text = if (c.pending) "$kind · saving…" else "$kind · $from · ${ago(c.createdAt)}"
        pin.imageTintList = ColorStateList.valueOf(getColor(if (c.pinned) R.color.copper_light else R.color.icon_soft))
        pin.alpha = if (c.pinned) 1f else 0.7f
        pin.contentDescription = if (c.pinned) "Unpin" else "Pin"
        open.visibility = if (c.url != null) View.VISIBLE else View.GONE

        val copy = View.OnClickListener { copy(c) }
        v.setOnClickListener(copy)
        v.findViewById<View>(R.id.c_copy).setOnClickListener(copy)
        open.setOnClickListener { c.url?.let { u -> ShelfFiles.openLink(this, u)?.let { toast(it) } } }
        if (c.pending) {
            v.alpha = 0.6f
        } else {
            pin.setOnClickListener { Sync.clipPin(this, c.id, !c.pinned) }
            v.findViewById<View>(R.id.c_delete).setOnClickListener { Sync.clipDelete(this, c.id); toast("Deleted") }
        }
        return v
    }

    private fun copy(c: Clip) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Covelit", c.copyText))
        toast("Copied")
    }

    private fun pasteAndSave() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty() else ""
        if (text.isEmpty()) { toast("Nothing to save. Copy a link or some text first."); return }
        Sync.clipAdd(this, text, "clip")
        toast("Saving to Clips…")
    }

    // ---------- Shelf ----------

    private fun renderShelf() {
        val files = store.shelf
        shelfList.removeAllViews()
        val inflater = LayoutInflater.from(this)
        files.forEach { f ->
            val v = inflater.inflate(R.layout.item_shelf, shelfList, false)
            v.findViewById<TextView>(R.id.s_name).text = f.name
            val from = if (f.device.equals("PC", ignoreCase = true)) "PC" else "Phone"
            v.findViewById<TextView>(R.id.s_meta).text = "${ShelfFile.formatSize(f.size)} · $from · ${ago(f.createdAt)}"
            v.setOnClickListener { openShelf(f) }
            v.findViewById<View>(R.id.s_delete).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete from your Shelf?")
                    .setMessage("${f.name} moves to the bin in your Google Drive, on your PC and phone.")
                    .setPositiveButton("Delete") { _, _ -> Sync.shelfDelete(this, f.id) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            shelfList.addView(v)
        }
        val uploading = store.uploading
        shelfStatus.visibility = if (uploading.isEmpty()) View.GONE else View.VISIBLE
        shelfStatus.text = "Uploading " + uploading.joinToString(", ") + "…"
        shelfEmpty.text = if (store.isConfigured) "No files yet. Tap Upload file, or share a file to Covelit." else SHELF_NEEDS_SYNC
        shelfEmpty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun pickFile() {
        if (!store.isConfigured) { toast(SHELF_NEEDS_SYNC); return }
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try {
            startActivityForResult(pick, REQ_PICK)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No file picker on this phone")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_DP) {
            if (resultCode == RESULT_OK && uri != null) {
                startActivity(Intent(this, CropActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            return
        }
        if (requestCode == REQ_INVOICE) {
            val row = invoiceRow
            invoiceRow = null
            if (resultCode == RESULT_OK && uri != null && row != null) uploadInvoice(uri, row, invoiceCreator)
            return
        }
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || uri == null) return
        val picked = ShelfFiles.describe(this, uri)
        if (picked.size > ShelfFile.PHONE_LIMIT) { toast(ShelfFile.TOO_BIG); return }
        scope.launch {
            val (staged, error) = withContext(Dispatchers.IO) { ShelfFiles.stage(applicationContext, uri, picked) }
            if (staged == null) { toast(error ?: "Couldn't read that file"); return@launch }
            Sync.shelfUpload(this@MainActivity, staged, picked.name, picked.mimeType)
            toast("Uploading ${picked.name}…")
            renderShelf()
        }
    }

    /** Small files download and open here. Bigger ones open in Google Drive. */
    private fun openShelf(f: ShelfFile) {
        if (f.size > ShelfFile.PHONE_LIMIT) { ShelfFiles.openLink(this, f.webLink)?.let { toast(it) }; return }
        toast("Opening ${f.name}…")
        scope.launch {
            try {
                val json = CovelitApi.call(store.personalUrl, store.secret, "shelf_download", mapOf("id" to f.id), timeoutMs = 120_000)
                val data = json.optString("data")
                val error = if (data.isEmpty() || json.isNull("data")) {
                    ShelfFiles.openLink(this@MainActivity, json.optString("url").ifBlank { f.webLink })
                } else {
                    val bytes = withContext(Dispatchers.Default) { android.util.Base64.decode(data, android.util.Base64.DEFAULT) }
                    withContext(Dispatchers.IO) { ShelfFiles.open(this@MainActivity, f, bytes) }
                }
                error?.let { toast(it) }
            } catch (e: CovelitException) {
                toast(e.message ?: "Couldn't open it")
                Sync.refreshShelf(this@MainActivity)
            } catch (e: IOException) {
                toast("Can't reach Google. Check your internet and try again.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                toast("Couldn't open it: ${e.message}")
            }
        }
    }


    private fun ago(iso: String): String {
        val t = try { java.time.Instant.parse(iso).toEpochMilli() } catch (e: Exception) { return "" }
        val m = (System.currentTimeMillis() - t) / 60_000
        return when {
            m < 1 -> "now"
            m < 60 -> "${m}m"
            m < 1440 -> "${m / 60}h"
            m < 10080 -> "${m / 1440}d"
            else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(t))
        }
    }

    private fun linkLabel(url: String?): String {
        val host = try { Uri.parse(url ?: "").host?.removePrefix("www.")?.removePrefix("m.") ?: "" } catch (e: Exception) { "" }
        return when {
            host == "instagram.com" -> "Instagram"
            host == "youtube.com" || host == "youtu.be" -> "YouTube"
            host == "x.com" || host == "twitter.com" -> "X"
            host.isNotEmpty() -> host
            else -> "Link"
        }
    }


    private fun test() {
        val u = url.text.toString().trim().ifBlank { store.teamUrl } // empty: the Team Web app URL
        val s = secret.text.toString().trim()
        CovelitApi.checkUrl(u)?.let { showStatus(it, false); return }
        if (s.isEmpty()) { showStatus("Paste your phone secret first", false); return }
        showStatus("Testing…", null)
        scope.launch {
            try {
                val json = CovelitApi.call(u, s, "list")
                val n = json.optJSONArray("todos")?.length() ?: 0
                showStatus("Connected. Found $n ${if (n == 1) "task" else "tasks"}. Tap Save to keep it.", true)
            } catch (e: CovelitException) {
                showStatus(e.message ?: "That didn't work", false)
            } catch (e: IOException) {
                showStatus("Can't reach Google. Check your internet and try again.", false)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                showStatus("That didn't work: ${e.message}", false)
            }
        }
    }

    private fun save() {
        val u = url.text.toString().trim()
        val s = secret.text.toString().trim()
        CovelitApi.checkUrl(u.ifBlank { store.teamUrl })?.let { showStatus(it, false); return }
        if (s.isEmpty()) { showStatus("Paste your phone secret first", false); return }
        store.url = u
        store.secret = s
        store.employee?.let { store.keepPersonalFor(it.employeeId) }
        store.lastError = ""
        Sync.uploadPhoneItems(this)
        Sync.refreshAll(this)
        Sync.schedulePeriodic(this)
        showStatus("Saved. Your To-Do, Clips, Shelf and Links sync with your own Drive now.", true)
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(secret.windowToken, 0)
        render()
    }

    private fun showStatus(text: String, ok: Boolean?) {
        status.visibility = View.VISIBLE
        status.text = text
        status.setTextColor(getColor(when (ok) { true -> R.color.ok; false -> R.color.warn; null -> R.color.text_muted }))
    }

    private fun pinWidget() {
        val manager = getSystemService(AppWidgetManager::class.java)
        if (manager != null && manager.isRequestPinAppWidgetSupported) {
            manager.requestPinAppWidget(ComponentName(this, CovelitWidgetProvider::class.java), null, null)
        } else {
            AlertDialog.Builder(this)
                .setTitle("Add the widget")
                .setMessage("Touch and hold an empty spot on your home screen, tap Widgets, find Covelit, then drag Covelit To-Do onto your screen.")
                .setPositiveButton("OK", null)
                .show()
        }
    }


    private fun saveCampaign(c: Campaign, fields: JSONObject) {
        Sync.campaignUpsert(this, c.rowId, fields)
        toast("Saving…")
    }

    private fun pickStatus(c: Campaign) {
        val labels = Campaign.STATUSES.map { if (it == "-") "No status" else it }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Status")
            .setSingleChoiceItems(labels, Campaign.STATUSES.indexOf(c.status)) { d, which ->
                d.dismiss()
                val picked = Campaign.STATUSES[which]
                if (picked == "Other") askOtherStatus(c)
                else if (picked != c.status) saveCampaign(c, JSONObject().put("status", picked))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askOtherStatus(c: Campaign) {
        val input = EditText(this).apply {
            setText(c.statusOther)
            hint = "Type the status"
            setSingleLine()
            this.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(80))
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Other status")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                saveCampaign(c, JSONObject().put("status", "Other").put("statusOther", input.text.toString().trim()))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickInvoice(c: Campaign) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, INVOICE_TYPES)
        invoiceRow = c.rowId
        invoiceCreator = c.name
        try {
            startActivityForResult(pick, REQ_INVOICE)
        } catch (e: android.content.ActivityNotFoundException) {
            invoiceRow = null
            toast("No file picker on this phone")
        }
    }

    private fun uploadInvoice(uri: Uri, rowId: String, creator: String) {
        val picked = ShelfFiles.describe(this, uri)
        if (picked.size > ShelfFile.PHONE_LIMIT) { toast(ShelfFile.TOO_BIG); return }
        if (picked.mimeType !in INVOICE_TYPES) { toast("Invoices must be a PDF or a picture (JPG, PNG or WebP)"); return }
        scope.launch {
            val (staged, error) = withContext(Dispatchers.IO) { ShelfFiles.stage(applicationContext, uri, picked) }
            if (staged == null) { toast(error ?: "Couldn't read that file"); return@launch }
            Sync.invoiceUpload(this@MainActivity, staged, picked.name, picked.mimeType, rowId, creator)
            toast("Uploading invoice…")
        }
    }

    private fun reuseInvoice(c: Campaign, data: CampaignData) {
        val invoices = data.invoicesFor(c.name).filter { it.url != c.invoice }
        if (invoices.isEmpty()) { toast("No other invoice from ${c.name.ifBlank { "this creator" }} yet"); return }
        AlertDialog.Builder(this)
            .setTitle("Reuse an invoice from ${c.name}")
            .setItems(invoices.map { it.label }.toTypedArray()) { _, which ->
                saveCampaign(c, JSONObject().put("invoice", invoices[which].url))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openSheet() {
        val url = store.sheetUrl.ifEmpty { store.employee?.sheetUrl?.takeIf { it.startsWith("https://docs.google.com/") } ?: "" }
        if (url.isEmpty()) { toast("Refresh first, then try again"); return }
        ShelfFiles.openLink(this, url)?.let { toast(it) }
    }

    private fun monthName(month: String?): String? = try {
        java.time.YearMonth.parse(month ?: "").month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }


    // ---------- Links ----------

    private fun renderLinks() {
        val links = store.links
        linkList.removeAllViews()
        val inflater = LayoutInflater.from(this)
        links.forEach { l ->
            val v = inflater.inflate(R.layout.item_link, linkList, false)
            v.findViewById<TextView>(R.id.l_name).text = l.name
            val open = View.OnClickListener { ShelfFiles.openLink(this, l.url)?.let { toast(it) } }
            v.setOnClickListener(open)
            v.findViewById<View>(R.id.l_open).setOnClickListener(open)
            if (l.pending) v.alpha = 0.6f
            else v.findViewById<View>(R.id.l_delete).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Remove ${l.name}?")
                    .setMessage("It leaves Links on your PC and phone.")
                    .setPositiveButton("Remove") { _, _ -> Sync.linkDelete(this, l.id) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            linkList.addView(v)
        }
        linkEmpty.text = when {
            links.isEmpty() && store.linksError.isNotEmpty() -> store.linksError
            else -> "Add the links you open every day. They show here and on your PC as one-tap buttons."
        }
        linkEmpty.visibility = if (links.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun addLink() {
        var u = linkUrl.text.toString().trim()
        if (u.isEmpty()) { linkUrl.requestFocus(); return }
        if (!u.contains("://")) u = "https://$u"
        val parsed = Uri.parse(u)
        if ((parsed.scheme != "https" && parsed.scheme != "http") || parsed.host.isNullOrBlank()) { toast("Paste a full web link"); return }
        val name = linkName.text.toString().trim().ifBlank { parsed.host!!.removePrefix("www.") }
        Sync.linkAdd(this, name, u)
        linkName.setText("")
        linkUrl.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(linkUrl.windowToken, 0)
        toast("Adding $name…")
    }


    private fun agoLong(millis: Long): String {
        val m = (System.currentTimeMillis() - millis) / 60_000
        return when {
            m < 1 -> "just now"
            m < 60 -> "${m}m ago"
            m < 1440 -> "${m / 60}h ago"
            else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(millis))
        }
    }


    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_HOME = "home"
        const val TAB_TODO = "home" // older widget links
        const val TAB_CAMPAIGNS = "campaigns"
        const val TAB_TEAM = "team"
        const val TAB_LINKS = "links"
        const val TAB_CLIPS = "clips"
        const val TAB_SHELF = "shelf"
        const val TAB_SETTINGS = "settings"
        private val TABS = listOf(
            Triple(TAB_HOME, "Home", R.drawable.ic_home),
            Triple(TAB_CAMPAIGNS, "Campaigns", R.drawable.ic_campaign),
            Triple(TAB_TEAM, "Team", R.drawable.ic_team),
            Triple(TAB_LINKS, "Quick Links", R.drawable.ic_link),
            Triple(TAB_CLIPS, "Clips", R.drawable.ic_paste),
            Triple(TAB_SHELF, "Shelf", R.drawable.ic_shelf),
            Triple(TAB_SETTINGS, "Settings", R.drawable.ic_settings),
        )
        private const val POKE_DEBOUNCE_MS = 900L
        private const val POLL_MS = 15_000L
        private const val REQ_PICK = 41
        private const val REQ_INVOICE = 42
        private const val REQ_DP = 43
        private const val REQ_CAL = 44
        private const val REQ_NOTIF = 45
        private const val SHELF_NEEDS_SYNC = "Shelf keeps files in your own Google Drive. Add personal sync in Settings › Advanced to use it."
        private val INVOICE_TYPES = arrayOf("application/pdf", "image/jpeg", "image/png", "image/webp")
    }
}
