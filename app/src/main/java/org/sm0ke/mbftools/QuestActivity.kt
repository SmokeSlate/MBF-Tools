package org.sm0ke.mbftools

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.delay
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.view.children
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Only a random plan identifier crosses the external intent boundary.
class PlanLinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        val staff = ChatLinks.staffToken(uri.toString())
        if (staff != null) {
            startActivity(QuestActivity.support(this).putExtra("plan", staff).putExtra("staff",true))
            finish()
            return
        }
        val token = uri?.lastPathSegment.orEmpty()
        if (uri?.scheme == "mbftools" && uri.host == "plan" && token.matches(Regex("[a-f0-9]{32}"))) {
            startActivity(QuestActivity.support(this).putExtra("plan", token))
        }
        finish()
    }
}

class QuestActivity : ComponentActivity() {
    companion object {
        private fun page(c: Context, name: String) = Intent(c, QuestActivity::class.java).putExtra("page",name)
        fun game(c: Context) = page(c,"game")
        fun setup(c: Context) = page(c,"setup")
        fun support(c: Context) = page(c,"support")
        fun advanced(c: Context) = page(c,"advanced")
        fun shell(c: Context) = page(c,"shell")
    }

    private lateinit var body: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var actions: LinearLayout
    private var queryChanged: ((String) -> Unit)? = null
    private var searchJob: kotlinx.coroutines.Job? = null
    private var currentLibrary = Library.Mods
    private var filterMode = 0
    private val librarySorts = mutableMapOf<Library, BeatSaverSort>()
    private var nextRandomPage = 0
    private lateinit var heading: TextView
    private val cards by lazy { StudioCards(this) }
    private val catalog by lazy { CatalogPages(this, cards, { gamePage() }, ::chooseFiles) }
    private val page get()=intent.getStringExtra("page")
    private val setupApproval get() = intent.getStringExtra("approvedStep")?.let { key ->
        GameApproval(key,intent.getLongExtra("deadline",0),requireNotNull(intent.getStringExtra("approvedBuild")),false,setupTarget)
    }
    private val setupTarget get() = intent.getStringExtra("setupTarget") ?: TARGET
    private val setupLocked get()=(page=="setup" && installing) || intent.getBooleanExtra("duringSetup",false)
    private lateinit var progress: ProgressBar
    private var cameraPromptShown = false
    private var running = false
    private var installing = false
    private var installTimer: kotlinx.coroutines.Job? = null
    private val gameButtons = mutableListOf<Button>()
    private var pageVersion = 0
    private val backGuard = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            android.widget.Toast.makeText(this@QuestActivity, "Wait for setup to finish.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) AppAnalytics.view(this, page)
        AppLog.init(this)
        setContentView(R.layout.activity_quest)
        body = findViewById(R.id.pageBody)
        tabs = findViewById(R.id.pageTabs)
        actions = findViewById(R.id.libraryActions)
        search = findViewById(R.id.librarySearch)
        search.doAfterTextChanged { queryChanged?.invoke(it.toString()) }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                queryChanged?.invoke(search.text.toString())
                true
            } else false
        }
        status = findViewById(R.id.pageStatus)
        heading = findViewById(R.id.pageTitle)
        progress = findViewById(R.id.pageProgress)
        studioNav(when(page) {
            "game" -> R.id.chatGame
            "support" -> R.id.chatDiagnostics
            "advanced","shell" -> R.id.chatAdvanced
            else -> 0
        },setupLocked)
        if (setupLocked && page=="support") findViewById<Button>(R.id.chatDiagnostics).setOnClickListener { finish() }
        onBackPressedDispatcher.addCallback(this, backGuard)
        when (intent.getStringExtra("page")) {
            "setup" -> if (savedInstanceState == null) runSetup() else setupError("Setup was interrupted. Check the installed game before retrying.")
            "advanced" -> Unit // Refresh in onResume after returning from the store.
            "game" -> gamePage()
            "shell" -> shellPage()
            "support" -> intent.getStringExtra("plan")?.let { planPage(it) } ?: supportPage()
            else -> finish()
        }
    }

    private fun title(text: String) {
        gameButtons.clear()
        pageVersion++
        heading.text = text
        heading.isVisible = text.isNotBlank()
        status.text = ""
        body.removeAllViews()
        tabs.removeAllViews()
        findViewById<ScrollView>(R.id.pageScroll).scrollTo(0,0)
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun note(value: String) = TextView(this).apply {
        textSize = 16f
        text = value
        setTextIsSelectable(true)
        setPadding(dp(8),dp(10),dp(8),dp(10))
        body.addView(this)
    }

    private fun input(label: String) = EditText(this).apply {
        hint = label
        setSingleLine(true)
        body.addView(this)
    }

    private fun action(label: String, primary: Boolean = false, parent: LinearLayout = body, click: () -> Unit): Button {
        val button = Button(this).apply {
            isAllCaps = false
            text = label
            textSize = 16f
            setPadding(dp(18),dp(12),dp(18),dp(12))
            setBackgroundResource(if (primary) R.drawable.chat_launch else R.drawable.studio_tile)
            setTextColor(android.graphics.Color.parseColor(if(primary)"#072922" else "#F4F6FF"))
            setOnClickListener { if (!running) click() }
        }
        parent.addView(button,LinearLayout.LayoutParams(if (parent === tabs) -2 else -1,-2).apply { setMargins(0,dp(5),dp(7),dp(5)) })
        return button
    }

    private val lockedControls = mutableListOf<View>()

    private var backupButton: Button? = null

    private fun busy(value: Boolean) {
        running = value
        progress.isVisible = value && !installing
        studioAvailability(setupLocked,value)
        fun lock(view: View) {
            if (view.isEnabled && (view.isClickable || view is EditText)) {
                lockedControls.add(view)
                view.isEnabled = false
            }
            if (view is android.view.ViewGroup) view.children.forEach(::lock)
        }
        if (value) {
            lock(body)
            lock(findViewById(R.id.libraryHeader))
            lock(findViewById(R.id.librarySort))
            lock(findViewById(R.id.sortMenu))
            lock(actions)
        } else {
            lockedControls.forEach { it.isEnabled = true }
            lockedControls.clear()
            backupButton?.isVisible = AppPrefs.lastGameBackup(this) != null
        }
        refreshGameButton()
    }

    override fun onResume() {
        super.onResume()
        if (page == "advanced" && !running) advancedPage()
        studioAvailability(setupLocked,running)
        refreshGameButton()
    }

    private fun refreshGameButton() {
        for (button in gameButtons) button.apply {
            isEnabled = !running && !installing && !setupLocked && gameLaunchIntent() != null
            alpha = if (isEnabled) 1f else 0.45f
        }
    }

    private fun <T> job(message: String, task: () -> T, passive: Boolean = false, failure: ((String) -> Unit)? = null,
                        saveRetry: ((SaveSource) -> Unit)? = null, complete: (T) -> Unit) {
        if (running) return
        // Background reads never lock navigation or overwrite a newer screen.
        val version = ++pageVersion
        if (!passive) busy(true)
        status.text = message
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(task) }
            if (isFinishing || isDestroyed || version != pageVersion) return@launch
            if (!passive) busy(false)
            status.text = ""
            result.onSuccess(complete).onFailure { error ->
                val detail = error.message?.take(600) ?: "Operation failed. Check Support and Debug."
                if (error !is PlaylistPaused) AppLog.error("Quest", detail)
                if ((installing || saveRetry != null) && error is SaveConflict) {
                    if (installing) setupError(detail) else backGuard.isEnabled = false
                    val retry = saveRetry ?: ::runSetup
                    AlertDialog.Builder(this@QuestActivity)
                        .setTitle("Which saves should the game use?")
                        .setMessage("$detail\n\n" + error.names.joinToString(", ") +
                            "\n\nChoose DataKeeper if you just reinstalled Beat Saber and want your previous progress.")
                        .setPositiveButton("DataKeeper") { _, _ -> retry(SaveSource.DATAKEEPER) }
                        .setNegativeButton("Current game") { _, _ -> retry(SaveSource.GAME) }
                        .setNeutralButton(android.R.string.cancel, null).show()
                } else if (failure != null) failure(detail)
                else if (installing) setupError(detail, error is MissingDiff) else status.text = detail
            }
        }
    }

    internal fun confirm(label: String, details: String, run: () -> Unit) {
        AlertDialog.Builder(this).setTitle(label).setMessage(details)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Continue") { _, _ -> run() }.show()
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { status.text = "Open $url in a browser." }
    }

    private fun launchGame() {
        if (!openGameIfReady()) status.text = getString(R.string.game_launch_unavailable)
    }

    private fun runSetup(source: SaveSource? = null) {
        title("Setting up Beat Saber")
        installing = true
        backGuard.isEnabled = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val tracker = installPanel()
        job("Checking your installation and available versions", {
            QuestAgent.use(applicationContext) {
                val approval = setupApproval
                if (approval==null) setup(tracker,source,setupTarget)
                else approval.track(RecoveryLedger(noBackupFilesDir)) { setup(tracker,source,setupTarget,approval) }
            }
        }) {
            installTimer?.cancel()
            installing = false
            AppPrefs.setSetupComplete(this,true)
            AppPrefs.setGameSetupPending(this, false)
            AppPrefs.setRequestedVersion(this,null)
            AppLog.info("Quest","Verified $setupTarget and its core mods.")
            if (setupApproval!=null) {
                setResult(RESULT_OK)
                finish()
                return@job
            }
            val next = if (setupTarget == TARGET) game(this).putExtra("verified",true)
                else advanced(this).putExtra("verifiedVersion",setupTarget)
            startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
    }

    internal fun installPanel(): InstallProgress {
        findViewById<View>(R.id.pageScroll).isVisible = false
        findViewById<View>(R.id.installPanels).isVisible = true
        status.isVisible = false
        val started = SystemClock.elapsedRealtime()
        fun elapsed() = ((SystemClock.elapsedRealtime() - started) / 1000).toInt()
        fun clock(seconds: Int) = "%02d:%02d".format(seconds / 60, seconds % 60)
        val log = findViewById<TextView>(R.id.installLog)
        val scroll = findViewById<ScrollView>(R.id.installScroll)
        val phases = findViewById<LinearLayout>(R.id.installStages)
        val bar = findViewById<ProgressBar>(R.id.installBar)
        val eta = findViewById<TextView>(R.id.installEta)
        val timer = findViewById<TextView>(R.id.installElapsed)
        val line = findViewById<TextView>(R.id.installCurrent)
        val percent = findViewById<TextView>(R.id.installPercent)
        log.text = ""
        phases.removeAllViews()
        fun phaseName(phase: InstallPhase) = if (phase == InstallPhase.PATCH)
            "Install ${setupTarget.substringBefore('_')} and core mods" else phase.label
        val rows = InstallPhase.entries.filter { it != InstallPhase.MODS || setupTarget == TARGET }
            .associateWith { cards.label(phases, phaseName(it), 16, true) }
        var latest = InstallUpdate(InstallPhase.CHECK, "Preparing the setup agent", 0)
        var updatedAt = 0
        fun tick() {
            val now = elapsed()
            timer.text = clock(now)
            val left = latest.secondsLeft(now, updatedAt)
            eta.text = when {
                left == null -> "Estimating time remaining…"
                left == 0 -> "Verified"
                left < 10 -> "Less than 10 sec left"
                else -> "About ${clock(left)} left"
            }
        }
        fun update(event: InstallUpdate) {
            if (isDestroyed || isFinishing) return
            latest = event
            updatedAt = elapsed()
            bar.progress = event.percent
            percent.text = "${event.percent}%"
            line.text = event.message + (event.filePercent?.let { " · $it%" } ?: "")
            tick()
            if (event.filePercent != null) return
            val follow = !scroll.canScrollVertically(1)
            log.append("${clock(updatedAt)}  ${event.message}\n")
            if (follow) scroll.post { scroll.scrollTo(0, log.height) }
            for ((phase, row) in rows) {
                val skipped = event.modsOnly && phase == InstallPhase.BACKUP
                val done = phase < event.phase || event.percent == 100
                val active = !done && phase == event.phase
                val mark = when { skipped -> "–"; done -> "✓"; active -> "●"; else -> "○" }
                row.text = "$mark   " + if (skipped) "No reinstall needed" else phaseName(phase)
                row.setTextColor(android.graphics.Color.parseColor(when {
                    active -> "#80F0D2"
                    done && !skipped -> "#F4F6FF"
                    else -> "#ACB9CE"
                }))
            }
        }
        update(latest)
        installTimer?.cancel()
        val timerJob = lifecycleScope.launch {
            while (true) {
                delay(1000)
                tick()
            }
        }
        installTimer = timerJob
        return InstallProgress { event ->
            runOnUiThread { if (timerJob.isActive) update(event) }
        }
    }

    private fun setupError(message: String, missing: Boolean = false) {
        installing = false
        installTimer?.cancel()
        findViewById<View>(R.id.installPanels).isVisible = false
        findViewById<View>(R.id.pageScroll).isVisible = true
        status.isVisible = true
        backGuard.isEnabled = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        studioAvailability(setupLocked)
        title(if (missing) "Choose a release channel" else "Setup paused")
        note(message)
        val history = findViewById<TextView>(R.id.installLog).text.toString()
        if (history.isNotEmpty()) action("View install logs") { showText("Install logs", history + message) }
        if (missing) action("Open Beat Saber in the store",true) { openGameStore() }
        if (setupApproval==null) action("Check again and resume",true) { runSetup() }
        else action("Return to request",true) { finish() }
        action("Support and Debug") { startActivity(support(this).putExtra("duringSetup",true)) }
        action("Advanced") { startActivity(advanced(this)) }
    }

    private fun libraryAction(label: String, click: () -> Unit) {
        val button = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            minWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(0xFF80F0D2.toInt())
            setOnClickListener { if (!running) click() }
        }
        actions.addView(button, LinearLayout.LayoutParams(-2,dp(46)))
    }

    private fun chooseFilter(options: List<String>) {
        val filter = findViewById<View>(R.id.libraryFilter)
        filter.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Filter ${currentLibrary.name.lowercase()}")
                .setSingleChoiceItems(options.toTypedArray(),filterMode) { dialog,index ->
                    filterMode = index
                    filter.setBackgroundResource(if (index == 0) R.drawable.studio_tile else R.drawable.studio_active)
                    queryChanged?.invoke(search.text.toString())
                    dialog.dismiss()
                }.show()
        }
    }

    private fun gamePage(tab: Library = Library.Mods) {
        title("")
        searchJob?.cancel()
        currentLibrary = tab
        filterMode = 0
        queryChanged = null
        search.setText("")
        search.hint = "Search ${tab.name.lowercase()}"
        findViewById<View>(R.id.libraryHeader).isVisible = true
        val sortable = tab == Library.Maps || tab == Library.Playlists
        findViewById<View>(R.id.sortMenu).isVisible = false
        findViewById<View>(R.id.librarySort).isVisible = sortable
        findViewById<View>(R.id.libraryFilter).apply {
            isVisible = !sortable
            setBackgroundResource(R.drawable.studio_tile)
        }
        actions.removeAllViews()
        status.setTextColor(0xFFACB9CE.toInt())
        val complete = intent.getBooleanExtra("verified", false)
        if (complete) intent.removeExtra("verified")
        val icons = listOf(R.drawable.library_mods, R.drawable.library_models, R.drawable.library_maps, R.drawable.library_playlists)
        Library.entries.forEach { kind ->
            val active = kind == tab
            val color = if (active) 0xFF80F0D2.toInt() else 0xFFACB9CE.toInt()
            val button = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = kind.name
                isAllCaps = false
                textSize = 15f
                minWidth = 0
                val pad = dp(if (resources.configuration.screenWidthDp >= 920) 16 else 9)
                setPadding(pad,0,pad,0)
                if (active) setBackgroundResource(R.drawable.studio_selected)
                setTextColor(color)
                val icon = getDrawable(icons[kind.ordinal])?.mutate()
                icon?.setTint(color)
                setCompoundDrawablesWithIntrinsicBounds(icon,null,null,null)
                compoundDrawablePadding = dp(8)
                setOnClickListener { if (!running) gamePage(kind) }
            }
            tabs.addView(button, LinearLayout.LayoutParams(-2,dp(46)).apply { marginEnd = dp(4) })
        }
        libraryAction("Import Files") { chooseFiles() }
        if (tab == Library.Mods) {
            fun reviewSetup() {
                confirm("Mod Beat Saber", getString(R.string.guide_step_launch_body)) { startActivity(setup(this)) }
            }
            catalog.installed = null
            libraryAction("＋ Add Mods") { catalog.showMods() }
            chooseFilter(listOf("All mods","Enabled","Disabled","Recommended"))
            val retry = action("Refresh installed mods") { gamePage() }
            val reconnect = action("Check connection") { startActivity(Intent(this, GuideActivity::class.java)) }
            job("Reading installed mods", { QuestAgent.use(applicationContext) {
                val state = status()
                state to needsCameraPatch(state)
            } }, passive = true) { (state, needsPatch) ->
                retry.isVisible = false
                reconnect.isVisible = false
                val app = state.optJSONObject("app_info")
                if (app == null) { status.text = "Install Beat Saber from your library first."; return@job }
                // Recover a completed manual install or a process exit before the success screen.
                if (AppPrefs.isGameSetupPending(this) && state.canResumeLaunch()) {
                    AppPrefs.setGameSetupPending(this, false)
                    refreshGameButton()
                    studioAvailability()
                }
                status.text = if (complete) "Setup complete  ·  1.40.8 and recommended mods verified" else "Beat Saber ${app.optString("version")}"
                if (app.optString("loader_installed") != "Scotland2" || app.optString("version") != TARGET) {
                    if (app.isNull("loader_installed")) action("Set up 1.40.8", true) { reviewSetup() }
                    else {
                        actions.removeAllViews()
                        action("Change Modded Version", true) { startActivity(advanced(this)) }
                    }
                    action("Advanced · Open MBF") { manualMbf() }
                    return@job
                }
                offerCameraPatch(needsPatch)
                val installed = state.mods()
                catalog.installed = installed.map { it.getString("id") }.toSet()
                val core = installed.filter { it.optBoolean("is_core") || it.getString("id") in QuestAgent.CORE_IDS }
                val optional = (installed - core.toSet()).filterNot { it.getString("id") == PACK_ID }
                val grid=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;body.addView(this) }
                fun render(query: String) {
                    val results = optional.filter { mod ->
                        mod.optString("name").contains(query,true) && when(filterMode) {
                            1 -> mod.optBoolean("is_enabled")
                            2 -> !mod.optBoolean("is_enabled")
                            3 -> targetPack.mods.any { it.id == mod.optString("id") }
                            else -> true
                        }
                    }.sortedBy { it.optString("name").lowercase() }
                    cards.grid(grid,results,if(resources.configuration.screenWidthDp>=750) 2 else 1) { cell,mod ->
                        val id=mod.getString("id")
                        val name=mod.getString("name")
                        val enabled=mod.getBoolean("is_enabled")
                        val detail="v"+mod.getString("version")+mod.optString("author").takeIf {it.isNotBlank()}?.let {" · $it"}.orEmpty()
                        cards.mod(cell,id,name,detail,enabled) {
                            if (!running) AlertDialog.Builder(this).setTitle(name).setItems(arrayOf(if(enabled) "Disable" else "Enable","Remove")) { _,i ->
                                editMod(if(i==1)"mod-remove" else if(enabled)"mod-disable" else "mod-enable",id)
                            }.show()
                        }
                    }
                }
                queryChanged = ::render
                render(search.text.toString())
                action("View core mods") {
                    showText("Core mods", core.joinToString("\n") {
                        it.getString("name") + " " + it.getString("version") + if (it.optBoolean("is_enabled")) "" else " · Missing"
                    })
                }
                action("Repair setup and restore recommendations") { reviewSetup() }
                action("Advanced · Open MBF") { manualMbf() }
            }
        } else libraryPage(tab)
    }

    private data class InstallationStatus(
        val game: GameInstallation?, val launchable: Boolean, val ready: Boolean, val needsPatch: Boolean
    )

    private fun advancedPage() {
        title("")
        val (tools,install)=cards.panels(body)
        cards.label(tools,"Tools",23,true,"#F4F6FF")
        cards.tile(tools,"Open MBF","Full manual modding interface") { manualMbf() }
        cards.tile(tools,"ADB shell","Review commands before running them") { startActivity(shell(this)) }
        cards.tile(tools,"Performance tuning","Refresh rate, CPU, GPU and quality profiles") {
            startActivity(Intent(this, MainActivity::class.java).putExtra("tuning",true))
        }
        if (BuildConfig.UMAMI_WEBSITE.isNotEmpty()) {
            val enabled = AppAnalytics.enabled(this)
            cards.tile(tools, "Usage analytics", if (enabled) "On" else "Off") {
                AlertDialog.Builder(this)
                    .setTitle("Usage analytics")
                    .setMessage(R.string.usage_analytics_info)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(if (enabled) "Turn off" else "Turn on") { _, _ ->
                        AppAnalytics.setEnabled(this, !enabled)
                        advancedPage()
                    }.show()
            }
        }
        cards.tile(tools,"Connection settings","Wireless debugging and advanced controls") { startActivity(Intent(this,MainActivity::class.java)) }
        cards.label(install,"Installation",23,true,"#F4F6FF")
        val packageId = AppPrefs.getGameId(this)
        val version = runCatching { packageManager.getPackageInfo(packageId,0).versionName }.getOrNull()
        fun detail(key: String, value: String): TextView {
            val row = cards.row(install)
            cards.label(cards.column(row),key,15)
            return cards.label(cards.column(row),value,15,true,"#F4F6FF").apply { gravity = android.view.Gravity.END }
        }
        detail("Package",packageId)
        detail("Game version",version ?: getString(R.string.game_not_installed))
        val loader = detail("Mod loader",if (version == null) getString(R.string.game_not_installed) else "Checking…")
        val pending = AppPrefs.requestedVersion(this)
        backupButton = action("Last save backup",parent=tools) {
            val backup = AppPrefs.lastGameBackup(this) ?: return@action
            showText("Shared save backup","$backup\n\nOnly shared saves are backed up. The official game does not automatically import this folder.")
        }.apply { isVisible = AppPrefs.lastGameBackup(this@QuestActivity) != null }
        if (version == null && packageId == GAME) {
            cards.tile(install,"Install Beat Saber","Get the official game from the Meta Store") { openGameStore() }
            action("Check installation",parent=install) { advancedPage() }
            if (pending != null) {
                cards.label(install,"After installing, start and close Beat Saber. Return here for $pending.",15)
                action("Cancel version change",parent=install) { clearVersionChange() }
            }
            return
        }
        if (packageId != GAME) {
            loader.text = getString(R.string.game_custom_package)
            cards.label(install,"Select the standard Beat Saber package in Connection settings to manage the installation.",15)
            return
        }
        var current: GameInstallation? = null
        val resume = if (pending != null) {
            val button = action("Continue to $pending",true,install) { current?.let { selectVersion(it,pending) } }
            action("Cancel version change",parent=install) { clearVersionChange() }
            button
        } else {
            cards.tile(install,"Mod Beat Saber","Run setup for 1.40.8 with recommended mods") {
                val game = current
                if (game != null && game.modded && game.version != TARGET) selectVersion(game,TARGET)
                else startActivity(Intent(this,GuideActivity::class.java))
            }
            null
        }
        val camera = if (version == TARGET && pending == null) {
            action("Patch virtual camera permissions", parent = install) {
                confirmCameraPatch(detectedBeatCam = false)
            }
        } else null
        val change = action(getString(R.string.change_modded_version),parent=install) { current?.let(::chooseVersion) }
        val remove = action(getString(R.string.unmod_game),parent=install) { current?.let { confirmRemoval(it,null) } }
        remove.setTextColor(android.graphics.Color.parseColor("#FFB9B4"))
        fun availability(button: Button, enabled: Boolean) {
            button.isEnabled = enabled
            button.alpha = if (enabled) 1f else 0.43f
        }
        resume?.let { availability(it,false) }
        camera?.let { availability(it, false) }
        availability(change,false)
        availability(remove,false)
        cards.tile(install,"Diagnostics","Check this Quest and review the local log") { startActivity(support(this)) }
        job("", { QuestAgent.use(applicationContext) {
            val state = status()
            InstallationStatus(state.installation(), state.canResumeLaunch(), state.gameReady(),
                pending == null && needsCameraPatch(state))
        } }, passive = true, failure = {
            loader.text = getString(R.string.status_unavailable)
            status.text = it
            action("Retry game check",parent=install) { advancedPage() }
        }) { (game, launchable, ready, needsPatch) ->
            if (game == null) {
                loader.text = getString(R.string.game_not_installed)
                action("Open Meta Store",parent=install) { openGameStore() }
                return@job
            }
            current = game
            loader.text = game.loader ?: getString(R.string.game_official)
            camera?.let {
                availability(it, ready)
                offerCameraPatch(needsPatch)
            }
            availability(change,true)
            availability(remove,game.modded)
            if (launchable && AppPrefs.isGameSetupPending(this)) {
                AppPrefs.setGameSetupPending(this,false)
                studioAvailability()
            }
            if (pending != null) {
                status.text = getString(R.string.game_version_pending,pending)
                resume?.let { availability(it,true) }
            } else if (intent.getStringExtra("verifiedVersion") == game.version) {
                status.text = getString(R.string.game_version_verified,game.version)
                intent.removeExtra("verifiedVersion")
            }
        }
    }

    private fun offerCameraPatch(needed: Boolean) {
        if (!needed || cameraPromptShown || setupLocked || AppPrefs.requestedVersion(this) != null) return
        // The user may have opened Add Mods while the background status check was running.
        if (page == "game") catalog.returnToLibrary()
        cameraPromptShown = true
        confirmCameraPatch(detectedBeatCam = true)
    }

    private fun confirmCameraPatch(detectedBeatCam: Boolean) {
        val reason = if (detectedBeatCam) "BeatCam is enabled, but Beat Saber needs virtual camera access. " +
            "You can patch later in Advanced > Installation."
        else "Requires modded Beat Saber 1.40.8 and Horizon OS v81 or newer. This does not install BeatCam."
        AlertDialog.Builder(this)
            .setTitle("Patch Beat Saber for BeatCam?")
            .setMessage("$reason\n\nClose Beat Saber first. MBF Tools will back up shared saves and reinstall " +
                "the game if needed. App-private data and downloaded music packs can be lost.")
            .setNegativeButton(if (detectedBeatCam) "Later" else "Cancel", null)
            .setPositiveButton("Patch Beat Saber") { _, _ -> patchVirtualCamera(detectedBeatCam) }
            .show()
    }

    private fun patchVirtualCamera(detectedBeatCam: Boolean, source: SaveSource? = null) {
        backGuard.isEnabled = true
        job("Checking and patching virtual camera permissions…", {
            QuestAgent.use(applicationContext) { patchVirtualCamera(source, detectedBeatCam) }
        }, failure = {
            backGuard.isEnabled = false
            status.text = it
        }, saveRetry = { patchVirtualCamera(detectedBeatCam, it) }) { changed ->
            backGuard.isEnabled = false
            showText("Virtual camera permissions", if (changed)
                "Beat Saber was patched. Restart the game to use virtual camera support." else
                "The virtual camera patch is already present. No changes were needed.")
        }
    }

    private fun openGameStore() = open("https://www.meta.com/experiences/2448060205267927/")

    private fun clearVersionChange() {
        AppPrefs.setRequestedVersion(this,null)
        advancedPage()
    }

    private fun chooseVersion(game: GameInstallation) {
        val versions = game.choices()
        if (versions.isEmpty()) {
            unavailableVersion(game)
            return
        }
        val labels = versions.map { version ->
            val suffix = if (version == TARGET) "Recommended" else "Core mods only"
            "$version   ·   $suffix"
        }
        AlertDialog.Builder(this).setTitle(getString(R.string.change_modded_version))
            .setItems(labels.toTypedArray()) { _, index -> selectVersion(game,versions[index]) }
            .setNegativeButton(android.R.string.cancel,null).show()
    }

    private fun unavailableVersion(game: GameInstallation) {
        val message = if (game.supported.isEmpty()) "MBF could not load supported versions. Check your connection and try again."
            else "No supported path from ${game.version}. Check Beat Saber’s release channels in your Quest library, install a supported build and try again."
        AlertDialog.Builder(this).setTitle("Version unavailable").setMessage(message)
            .setPositiveButton("Check again") { _, _ -> advancedPage() }
            .setNeutralButton("Open Meta Store") { _, _ -> openGameStore() }
            .setNegativeButton(android.R.string.cancel,null).show()
    }

    private fun selectVersion(game: GameInstallation, target: String) {
        if (game.version == target && game.loader == "Scotland2") {
            confirm("Resume setup for $target?", "Check the installed game and repair missing core mods.") {
                startActivity(setup(this).putExtra("setupTarget",target))
            }
            return
        }
        if (target !in game.choices()) {
            unavailableVersion(game)
            return
        }
        if (game.modded) {
            confirmRemoval(game,target)
            return
        }
        val mods = if (target == TARGET) "Setup installs recommended mods." else
            "Setup installs core mods only. Manage this version through Open MBF. Other versions may crash."
        confirm("Mod Beat Saber $target?", "$mods\n\nSetup backs up shared saves and reinstalls Beat Saber. App-private data and downloaded music packs can be lost.") {
            startActivity(setup(this).putExtra("setupTarget",target))
        }
    }

    private fun confirmRemoval(game: GameInstallation, next: String?, approval: GameApproval? = null,
                               refresh: (() -> Unit)? = null) {
        val step = if (next == null) "Reinstall the official game from the Meta Store to play without mods. The store does not restore the local backup."
            else if (approval!=null) "Reinstall from the Meta Store, start and close Beat Saber, then reopen this request. The Store version must support a switch to $next. You may need to reinstall mods."
            else "Reinstall from the Meta Store, start and close Beat Saber, then return to Advanced for $next. The store build must have a compatible downgrade path. You may need to reinstall mods."
        AlertDialog.Builder(this).setTitle(if (next == null) "Unmod Game?" else "Switch to $next?")
            .setMessage("This uninstalls Beat Saber ${game.version}. Close the game first. Restore changes cannot undo an uninstall.\n\n" +
                "MBF Tools backs up shared saves before removal. Android app-private data and downloaded music packs can be lost.\n\n$step")
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton("Back up and uninstall") { _, _ -> removeGame(game,next,approval,refresh) }.show()
    }

    private fun removeGame(game: GameInstallation, next: String?, approval: GameApproval?, refresh: (() -> Unit)?,
                           source: SaveSource? = null) {
        backGuard.isEnabled = true
        job("Checking the game and backing up shared saves…", {
            QuestAgent.use(applicationContext) {
                if (approval==null) removeModdedGame(game,next,source)
                else approval.track(RecoveryLedger(noBackupFilesDir)) { removeModdedGame(game,next,source,approval) }
            }
        }, failure = {
            backGuard.isEnabled = false
            status.text = it
        }, saveRetry = { removeGame(game,next,approval,refresh,it) }) { path ->
            backGuard.isEnabled = false
            if (refresh!=null) refresh() else advancedPage()
            val followUp = if (refresh!=null) "Install the official game from the Meta Store. Start and close it, then check this request again."
                else if (next == null) "Install Beat Saber from the Meta Store to finish unmodding."
                else "Install the official game, start and close it, then return to Advanced and choose Continue to $next."
            AlertDialog.Builder(this).setTitle("Modded game removed")
                .setMessage("$followUp\n\nShared save backup\n$path")
                .setPositiveButton("Open Meta Store") { _, _ -> openGameStore() }
                .setNegativeButton("Later",null).show()
        }
    }

    private val manualBrowser = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        // Advanced refreshes in onResume. Manage Game also needs a fresh mod list after MBF.
        if (page == "game") gamePage()
    }

    private fun manualMbf() {
        job("Connecting to MBF", {
            val device = headset()
            val url = BridgeManager.startOrGetBrowserUrl(this,MbfConfig.APP_URL)
            Intent(this,BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL,url)
                .putExtra(BrowserActivity.EXTRA_CONNECTED_DEVICE_NAME,device)
        }) { manualBrowser.launch(it) }
    }

    private fun editMod(op: String, id: String, fromPlan: Boolean = false) {
        val label = op.removePrefix("mod-").replaceFirstChar { it.uppercase() } + " " + id
        confirm(label, "Close Beat Saber first. This may also change dependent mods. Restart the game after applying.") {
            job(label, {
                QuestAgent.use(applicationContext) {
                    if (op == "mod-add") addMod(id) else change(id,op)
                    cameraPatchNeeded
                }
            }) { needsPatch ->
                if (fromPlan) {
                    status.text = "Change applied. Restart Beat Saber."
                    offerCameraPatch(needsPatch)
                } else {
                    // Let the refreshed mod list finish before offering a patch.
                    gamePage()
                }
            }
        }
    }

    internal fun installFromCatalog(label: String, operation: QuestAgent.() -> String, finished: (String, Boolean) -> Unit) {
        searchJob?.cancel()
        val previous = status.text
        fun done(message: String, success: Boolean) {
            status.text = previous
            finished(message, success)
        }
        job(label, { QuestAgent.use(applicationContext) { operation() to cameraPatchNeeded } },
            failure = { done(it, false) }) { (message, needsPatch) ->
            done(message, true)
            // Closing Add Mods refreshes the installed list, which verifies the patch is still needed.
            if (needsPatch && !cameraPromptShown) catalog.returnToLibrary()
        }
    }

    private fun chooseFiles() {
        searchJob?.cancel()
        runCatching { pickFiles.launch(arrayOf("*/*")) }.onFailure {
            status.text = "The Android file picker is unavailable. Open MBF in Advanced to import."
        }
    }

    private val pickFiles = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isEmpty()) return@registerForActivityResult
        confirm("Import ${files.size} file(s)?",
            "Close Beat Saber first. Only choose files you trust. Mods run code on this headset. Existing content may be replaced.") {
            job("Importing files", {
                QuestAgent.use(applicationContext) {
                    files.mapIndexed { index, uri ->
                        var name = "File ${index+1}"
                        runCatching {
                            name = contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: error("Missing file name.")
                            val label = "Importing ${index+1} of ${files.size} · $name"
                            runOnUiThread { status.text = label }
                            val extension = name.substringAfterLast('.', "").lowercase()
                            val kind = importKind(extension)
                            val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { it.readLimited(64_000_000) }
                            importLocal(bytes,extension,kind)
                            "$name · Imported"
                        }.getOrElse { "$name · ${it.message ?: "Import failed"}" }
                    } to cameraPatchNeeded
                }
            }) { (results, needsPatch) ->
                showText("Import results",results.joinToString("\n")).setOnDismissListener {
                    if (!isFinishing && !isDestroyed) {
                        gamePage(if (needsPatch) Library.Mods else currentLibrary)
                    }
                }
            }
        }
    }

    private fun bindSort(kind: Library) {
        val order = findViewById<Button>(R.id.sortOrder)
        val direction = findViewById<Button>(R.id.sortDirection)
        val menu = findViewById<View>(R.id.sortMenu)
        val choices = findViewById<LinearLayout>(R.id.sortOptions)
        val options = BeatSaverOrder.forLibrary(kind)
        var sort = librarySorts.getOrPut(kind) { BeatSaverSort() }
        nextRandomPage = 0

        fun render() {
            order.text = sort.order.label
            order.contentDescription = getString(R.string.sort_by, sort.order.label)
            val random = sort.order == BeatSaverOrder.Random
            direction.setText(when {
                random -> R.string.sort_again
                sort.ascending -> R.string.sort_up
                else -> R.string.sort_down
            })
            direction.contentDescription = getString(when {
                random -> R.string.sort_shuffle
                sort.ascending -> R.string.sort_ascending
                else -> R.string.sort_descending
            })
            choices.children.forEachIndexed { index, view ->
                view.isSelected = options[index] == sort.order
                view.setBackgroundResource(if (view.isSelected) R.drawable.studio_selected else 0)
                (view as Button).setTextColor(if (view.isSelected) 0xFF80F0D2.toInt() else 0xFFACB9CE.toInt())
            }
        }

        fun applySort(value: BeatSaverSort, page: Int = 0) {
            if (running) return
            menu.isVisible = false
            searchJob?.cancel()
            sort = value
            librarySorts[kind] = sort
            render()
            browse(kind, search.text.toString(), page)
        }

        choices.removeAllViews()
        for (option in options) {
            val button = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = option.label
                isAllCaps = false
                textSize = 15f
                maxLines = 1
                minWidth = 0
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    if (option == sort.order) menu.isVisible = false
                    else applySort(BeatSaverSort(option))
                }
            }
            choices.addView(button, LinearLayout.LayoutParams(-2, dp(46), 1f))
        }
        order.setOnClickListener { menu.isVisible = !menu.isVisible }
        direction.setOnClickListener {
            if (sort.order == BeatSaverOrder.Random) applySort(sort, nextRandomPage)
            else applySort(sort.copy(ascending = !sort.ascending))
        }
        render()
    }

    private fun libraryPage(kind: Library) {
        libraryAction("On headset") { localLibrary(kind) }
        if (kind == Library.Models) chooseFilter(listOf("All models","Sabers","Walls","Notes","Verified only"))
        else bindSort(kind)
        queryChanged = { query ->
            searchJob?.cancel()
            nextRandomPage = 0
            searchJob = lifecycleScope.launch {
                delay(350)
                if (!running && currentLibrary == kind) browse(kind,query,0)
            }
        }
        browse(kind,"",0)
    }

    private fun browse(kind: Library, query: String, page: Int) {
        val filter = filterMode
        val sort = librarySorts[kind] ?: BeatSaverSort()
        body.removeAllViews()
        job("Loading ${kind.name.lowercase()}…", { QuestCatalog.search(kind,query,page,filter,sort) },passive=true) { results ->
            nextRandomPage = if (results.hasNext) page + 1 else 0
            val items = results.items
            findViewById<ScrollView>(R.id.pageScroll).scrollTo(0,0)
            status.text=when(kind) {
                Library.Models -> "BeatMods · Quest sabers, walls and notes"
                Library.Playlists -> "BeatSaver · Playlists"
                else -> "BeatSaver · Maps"
            }
            if (page > 0) action("Previous page") { browse(kind,query,page-1) }
            val grid=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;body.addView(this) }
            cards.grid(grid,items,(resources.configuration.screenWidthDp/220).coerceIn(2,4)) { cell,item ->
                val details = {
                    if (!running) {
                        searchJob?.cancel()
                        catalog.showItem(item)
                    }
                }
                val metric = when (sort.order) {
                    BeatSaverOrder.Rating -> item.facts["Rating"]
                    BeatSaverOrder.Duration -> item.facts["Length"]
                    else -> null
                }
                val card = if (metric == null) item else item.copy(subtitle = "$metric  ·  ${item.subtitle}".trimEnd(' ', '·'))
                cards.download(cell,card,details)
                if (item.kind == Library.Maps) catalog.mapActions(cell,item,details,status)
            }
            if (results.hasNext) action("Next page") { browse(kind,query,page+1) }
        }
    }

    private fun localLibrary(kind: Library) {
        searchJob?.cancel()
        job("Reading library", {
            requireDefaultGame()
            val depth = if (kind == Library.Models) 2 else 1
            val type = if (kind == Library.Maps) "d" else "f"
            command(headset(), "cd ${kind.root} && find . -mindepth 1 -maxdepth $depth -type $type -print0")
                .split('\u0000').filter { it.startsWith("./") }.map { it.removePrefix("./") }
                .filter { when (kind) {
                    Library.Models -> it.substringAfterLast('.').lowercase() in QuestCatalog.modelExtensions
                    Library.Playlists -> it.endsWith(".bplist",true) || it.endsWith(".json",true)
                    else -> true
                } }.sorted()
        }) { paths ->
            body.removeAllViews()
            queryChanged = null
            search.setText("")
            search.hint = "Filter ${paths.size} items"
            actions.removeAllViews()
            libraryAction("Import Files") { chooseFiles() }
            libraryAction("Downloads") { gamePage(kind) }
            findViewById<View>(R.id.libraryFilter).isVisible = false
            findViewById<View>(R.id.librarySort).isVisible = false
            findViewById<View>(R.id.sortMenu).isVisible = false
            status.text = "${kind.name} on headset"
            val fixed = body.childCount
            fun display() {
                body.removeViews(fixed, body.childCount - fixed)
                paths.filter { it.contains(search.text.toString(),true) }.take(60).forEach { path ->
                    action(path) {
                        confirm("Move to backup?", "$path will be moved out of the active library. Close Beat Saber first.") {
                            job("Moving to backup", {
                                requireDefaultGame()
                                require(path.split('/').none { it.isBlank() || it == ".." || it == "." })
                                val quoted = path.replace("'", "'\\''")
                                val dest = "/sdcard/MBFTools/Removed/${java.util.UUID.randomUUID()}"
                                command(headset(), "mkdir -p $dest && mv '${kind.root}/$quoted' $dest/")
                                dest
                            }) {
                                if (kind == Library.Maps) catalog.forgetMaps()
                                gamePage(kind)
                                status.text = "Moved to $it"
                            }
                        }
                    }
                }
            }
            queryChanged = { display() }
            display()
        }
    }

    private fun shellPage() {
        title("Local ADB shell")
        note("Only run commands you understand. A shell command can erase files or change headset settings.")
        val field = input("Enter a command")
        action("Review command",true) {
            val cmd = field.text.toString().trim()
            if (cmd.isNotEmpty()) confirm("Run on this headset?",cmd) {
                job("Running command", {
                    val result = AdbManager.shellArgs(this,headset(),listOf(cmd))
                    "Exit ${result.exitCode}\n${result.stdout}\n${result.stderr}".takeLast(12000)
                }) { note(it) }
            }
        }
    }

    private fun supportPage() {
        title("")
        val (report,contact)=cards.panels(body)
        cards.label(report,"On-device checks",22,true,"#F4F6FF")
        val finding=cards.label(report,"Reading local logs…",16,lines=12)
        cards.label(contact,"Contact support",22,true,"#F4F6FF")
        cards.label(contact,"Your log stays here until you approve sharing.",15)
        var current: Pair<JSONObject,String>?=null
        val discord = cards.tile(contact,"Discord","Recommended · Review the summary and log link") {
            current?.let { share(it.first,it.second) }
        }.apply { isEnabled = false; alpha = 0.43f }
        cards.tile(contact,"Support chat","Message support or choose Send Log in chat") {
            startActivity(SupportChatActivity.intent(this).putExtra("duringSetup",setupLocked))
        }
        cards.tile(contact,"Setup guide","Review the headset instructions") {
            if (setupLocked) finish() else startActivity(Intent(this,GuideActivity::class.java))
        }
        cards.tile(contact,"Troubleshooting","Fix guide, FAQ and contact options") {
            val tools=listOf("Troubleshooting guide","FAQ","Discord without a log")+
                if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) listOf("Remote support · Debug") else emptyList()
            AlertDialog.Builder(this).setItems(tools.toTypedArray()){ _,i -> when(i) {
                0 -> open("https://wiki.mbf.tools/fix/")
                1 -> open("https://wiki.mbf.tools/faq")
                2 -> open(getString(R.string.support_discord_url))
                else -> startActivity(Intent(this,SupportActivity::class.java))
            } }.show()
        }
        if (!setupLocked && !AppPrefs.isGameSetupPending(this)) {
            action("Automatic troubleshooting",parent=report) {
                confirm("Run automatic troubleshooting?",
                    "Close Beat Saber. MBF Tools will check song files, repair trailing NUL bytes, move confirmed broken maps to backup and disable an optional mod in the first crash frame with its required dependents. A crash frame is a clue, not proof. You can restore changes here. No report is sent.") {
                    job("Checking mods and songs. Keep MBF Tools open.", {
                        QuestRecovery.run(applicationContext)
                    }) { summary ->
                        supportPage()
                        showText("Automatic troubleshooting",summary)
                    }
                }
            }
            action("Restore changes",parent=report) { recoveryPage() }
        }
        action("Check again",parent=report) { supportPage() }
        job("Checking this headset. Logs stay here until you share them.", {
            val payload = LibraryDiagnostic.collectHeadset(applicationContext)
            val setup = payload.getJSONObject("setup")
            val game = payload.getJSONObject("beatSaber")
            val frames = payload.optString("latestBeatSaberCrash")
            val trackingBlock = payload.optBoolean("recentTrackingWarning")
            val check = HeadsetCheck(payload.getJSONObject("device").optString("model"),game.optString("versionName"),
                setup.optBoolean("developerModeEnabled"),setup.optBoolean("wirelessDebuggingEnabled"),
                setup.optString("connectedDevice").isNotBlank(),game.optBoolean("installed"),
                payload.getJSONObject("network").optBoolean("hasInternetCapability"),
                payload.optJSONObject("beatSaberLogs")?.optJSONArray("lines")?.join("\n").orEmpty() + "\n" + frames,
                payload.optString("logsText"), trackingBlock)
            val issues = check.findings().ifEmpty { listOf("No known cause found. Describe what happened just before the problem.") }
            val summary = "${check.model} · Beat Saber ${check.version.ifBlank { "unknown" }}\n" + issues.joinToString("\n")
            payload to summary
        }, passive = true) { (payload, summary) ->
            current=payload to summary
            discord.isEnabled = true
            discord.alpha = 1f
            finding.text=summary
            cards.label(report,LibraryDiagnostic.summary(payload),15)
            action("Review local log",parent=report) { showText("Local diagnostics",payload.toString(2)) }
            if (!setupLocked && gameLaunchIntent()!=null) {
                if (payload.optString("latestBeatSaberCrash").contains("libcustom-types.so")) {
                    action("Try core mods only",true,report) {
                        confirm("Disable optional mods?", "Close Beat Saber first. This disables all optional mods, including the recommended pack. Your downloads stay installed. Re-enable mods in Manage Game.") {
                            job("Disabling optional mods", {
                                QuestAgent.use(applicationContext) { disableOptionalMods() }
                            }) {
                                supportPage()
                                status.text = "Core mods verified. Try the same song again."
                            }
                        }
                    }
                }
                action("Try opening again",true,report) { launchGame() }
            }
        }
    }

    private fun copy(value: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("MBF Tools",value))
    }

    private fun showText(label: String, value: String): AlertDialog {
        return AlertDialog.Builder(this).setTitle(label).setMessage(value)
            .setPositiveButton("Copy") { _, _ -> copy(value) }.setNegativeButton("Close",null).show()
    }

    private fun share(payload: JSONObject, summary: String) {
        confirm("Upload diagnostics?", "$summary\n\n${LibraryDiagnostic.summary(payload)}\n\nDevice details, installed mods and logs will be accessible to anyone with the code for up to 30 days. The app copies the summary and log link. You choose when to send them.") {
            job("Uploading the reviewed log", { DiagnosticsShareClient.upload(DebugShareHelper.currentBackendUrl(),payload) }) { receipt ->
                copy("$summary\n${receipt.command}\n${receipt.viewerUrl}")
                status.text = "Copied the summary and log link. Paste them in the support channel."
                open(getString(R.string.support_discord_url))
            }
        }
    }

    private fun recoveryPage() {
        title("Restore changes")
        job("Reading local recovery records", { RecoveryLedger(noBackupFilesDir).entries() }) { entries ->
            if (entries.isEmpty()) note("No changes to restore.")
            entries.forEach { entry ->
                val label = entry.getString("label")
                action("Undo · $label") {
                    confirm("Undo this change?", "$label\n\nClose Beat Saber first. New downloads will be moved to backup. Conflicting files will stay in place.") {
                        job("Restoring", { QuestRecovery.restore(applicationContext,entry.getString("id")) }) {
                            recoveryPage()
                            status.text = "Restored. Restart Beat Saber."
                        }
                    }
                }
            }
            action("Back to support") { supportPage() }
        }
    }

    private fun reviewRoute(token: String, plan: JSONObject, index: Int) =
        ResultRoute.review(token,plan,index) { url ->
            JSONObject(questDownload(url,2048,true,10000).toString(Charsets.UTF_8))
        }.also { it.checkTime() }

    private fun previewResult(route: ResultRoute, result: ReviewedResult) {
        AlertDialog.Builder(this).setTitle("Send this result?")
            .setMessage("Destination · ${route.destination}\n\n${result.text}")
            .setNegativeButton("Keep local",null)
            .setPositiveButton("Send result") { _,_ ->
                job("Sending the reviewed result", {
                    route.checkTime()
                    runCatching { result.send() }.getOrElse {
                        error("Delivery unconfirmed. Tap the same button to retry this result without repeating the action.")
                    }
                }) { status.text="Sent to ${route.destination}" }
            }.show()
    }

    private var refreshAfterSetup: (() -> Unit)? = null
    private val supportSetup = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        val refresh = refreshAfterSetup
        refreshAfterSetup = null
        refresh?.invoke()
    }

    private fun gameStep(token: String, plan: JSONObject, index: Int, step: JSONObject) {
        val request = runCatching { GameRequest.parse(step) }.getOrNull()
        if (request==null || setupLocked) {
            note("Invalid installation request or setup in progress.")
            return
        }
        val key = digest("plan:$token:$index".toByteArray())
        fun checkGame() {
            title("Beat Saber installation")
            job("Checking Beat Saber and the support destination", {
                val route = reviewRoute(token,plan,index)
                val snapshot = QuestAgent.use(applicationContext) { status() }
                route to request.review(snapshot,AppPrefs.requestedVersion(this),AppPrefs.isGameSetupPending(this))
            }, failure = { message ->
                note(message)
                action("Retry check") { checkGame() }
                action("Back to suggested steps") { planPage(token) }
            }) { (route,review) ->
                note(review.text)
                note("You can send one update. Check again after reinstalling to share the final status with ${route.destination}")
                if (review.store) action("Open Meta Store",true) { openGameStore() }
                val game = review.change
                if (game!=null) {
                    val approved = GameApproval(key,route.expiresAt,game.version,game.modded,review.target)
                    val target = review.target
                    if (game.modded) {
                        action("Review uninstall and backup") {
                            confirmRemoval(game,target,approved,::checkGame)
                        }
                    } else if (target!=null) {
                        action("Review setup for $target") {
                            confirm("Install modded Beat Saber $target?",
                                "Close Beat Saber first. Setup backs up shared saves and reinstalls the game. App-private data and downloaded music packs can be lost.\n\n${review.text}") {
                                refreshAfterSetup = ::checkGame
                                supportSetup.launch(setup(this).putExtra("setupTarget",target)
                                    .putExtra("approvedStep",key).putExtra("deadline",route.expiresAt)
                                    .putExtra("approvedBuild",game.version))
                            }
                        }
                    }
                }
                action("Check again") { checkGame() }
                val result = ReviewedResult(review.text) { body -> DiscordLogRequest.submit(route.url,body) }
                action("Review status to send") { previewResult(route,result) }
                action("Back to suggested steps") { planPage(token) }
            }
        }
        action("${index+1}. ${request.label} · Check installation") { checkGame() }
    }

    private fun libraryStep(token: String, plan: JSONObject, index: Int, step: JSONObject) {
        val request = runCatching { LibraryRequest.parse(step) }.getOrNull()
        if (request==null || setupLocked || AppPrefs.isGameSetupPending(this)) {
            note("This file request is invalid or unavailable during setup.")
            return
        }
        var reviewed: ReviewedResult? = null
        action("${index+1}. ${request.label}") {
            job("Checking the destination", {
                reviewRoute(token,plan,index)
            }) { route ->
                val previous = reviewed
                if (previous!=null) {
                    previewResult(route,previous)
                    return@job
                }
                val description = if (request.changes) "Close Beat Saber. You can undo this in Support and Debug."
                    else "This reads local data only."
                confirm(if (request.changes) "Apply change?" else "Read on headset?",
                    "${request.label}\n${request.root}\n\n$description\n\nYou can review the result before sending it to ${route.destination}") {
                    job("${request.label}…", {
                        route.checkTime()
                        QuestRecovery.perform(applicationContext,request,token,index)
                    }) { result ->
                        val response = ReviewedResult(result) { body -> DiscordLogRequest.submit(route.url,body) }
                        reviewed = response
                        previewResult(route,response)
                    }
                }
            }
        }
    }

    private fun planPage(token: String) {
        title("Suggested steps")
        job("Checking the support link", {
            val staff = intent.getBooleanExtra("staff",false)
            val origin = if (staff) ChatLinks.STAFF else DebugShareHelper.currentBackendUrl()
            val bytes = questDownload(origin+"/plan/"+token,8192,true)
            val plan = JSONObject(bytes.toString(Charsets.UTF_8))
            require(plan.getJSONArray("steps").length() in 1..8)
            plan to DiscordLogRequest.review(token, staff, plan)
        }) { (plan, discord) ->
            if (discord != null) {
                discordLogPage(discord, plan.getLong("expiresAt"))
                return@job
            }
            note("Choose which steps to run. Game and file requests show a separate preview before sending. Send Log uploads diagnostics and adds a link to your draft. Anyone with the link can read the report for 30 days. Tap Send in chat to share your message.")
            val labels = mapOf("log" to "Send Log", "launch" to "Open Beat Saber",
                "diagnostic" to "Send Log · mods, songs, recent plays and playlists",
                "screenshot" to "Take a screenshot","video" to "Record a video",
                "mod-add" to "Add","mod-enable" to "Enable","mod-disable" to "Disable","mod-remove" to "Remove")
            plan.getJSONArray("steps").objects().forEachIndexed { i, step ->
                val op = step.optString("action")
                if (intent.getBooleanExtra("staff",false) && op in GameRequest.actions) {
                    gameStep(token,plan,i,step)
                    return@forEachIndexed
                }
                if (intent.getBooleanExtra("staff",false) && op in LibraryRequest.labels) {
                    libraryStep(token,plan,i,step)
                    return@forEachIndexed
                }
                val label = labels[op] ?: return@forEachIndexed
                if ((setupLocked || AppPrefs.isGameSetupPending(this)) && (op.startsWith("mod-") || op=="launch")) {
                    note("$label is unavailable during setup.")
                    return@forEachIndexed
                }
                val id = step.optString("id")
                if (op.startsWith("mod-") && !LiveMods.validId.matches(id)) return@forEachIndexed
                val button = action("${i+1}. $label $id") {
                    if (System.currentTimeMillis() >= plan.optLong("expiresAt")) {
                        status.text = "This support link expired."
                    } else when (op) {
                        "log","diagnostic","screenshot","video" -> startActivity(
                            SupportChatActivity.intent(this).putExtra("draft",op).putExtra("duringSetup",setupLocked))
                        "launch" -> launchGame()
                        else -> editMod(op,id,true)
                    }
                }
                if (op == "launch") {
                    gameButtons.add(button)
                    refreshGameButton()
                }
            }
            action("Return to chat") { startActivity(SupportChatActivity.intent(this).putExtra("duringSetup",setupLocked)) }
        }
    }

    private fun discordLogPage(request: DiscordLogRequest, expiresAt: Long) {
        title("Share diagnostics with Discord?")
        note("SmokeBot will post your log link in ${request.destination}.")
        when (request.state) {
            "sent" -> note("This request has already been completed.")
            "pending" -> note("This request is being processed. Check Discord before requesting another link.")
            else -> {
                note("Accepting uploads device details, installed mods, songs, recent plays, playlists, troubleshooting history and logs. Everyone who can see that channel can open the link. Anyone with the link can read your report for 30 days.")
                action("Accept and send to Discord", true) {
                    job("Sending diagnostics to Discord…", {
                        check(System.currentTimeMillis() < expiresAt) { "This support link expired." }
                        request.accept {
                            val payload = LibraryDiagnostic.collectHeadset(applicationContext)
                            DiagnosticsShareClient.upload(DebugShareHelper.currentBackendUrl(), payload).code
                        }
                    }) {
                        title("Log sent")
                        note("SmokeBot posted the link in ${request.destination}.")
                        action("Done", true) { finish() }
                    }
                }
            }
        }
        action("Close") { finish() }
    }
}
