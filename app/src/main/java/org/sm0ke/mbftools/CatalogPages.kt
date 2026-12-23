package org.sm0ke.mbftools

import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import java.util.concurrent.atomic.AtomicBoolean
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.allViews
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep the underlying library, results and scroll positions alive while inspecting an item. */
internal class CatalogPages(
    private val host: QuestActivity,
    private val cards: StudioCards,
    private val refreshMods: () -> Unit,
    private val chooseFiles: () -> Unit
) {
    private val library = host.findViewById<View>(R.id.pageContent)
    private val stack = host.findViewById<FrameLayout>(R.id.catalogPages)
    private val top get() = stack.getChildAt(stack.childCount - 1)
    private var installing = false
    private var modsChanged = false
    private var renderMods: (() -> Unit)? = null
    private val addedMaps = mutableSetOf<String>()
    private var trackJob: Job? = null
    var installed: Set<String>? = null
        set(value) {
            field = value
            renderMods?.invoke()
        }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = pop()
    }

    init {
        host.onBackPressedDispatcher.addCallback(back)
        host.findViewById<Button>(R.id.chatGame).setOnClickListener {
            returnToLibrary()
        }
    }

    fun returnToLibrary() {
        if (!installing) while (stack.childCount > 0) pop()
    }

    private fun push(layout: Int, previous: String): View {
        library.isVisible = false
        top?.isVisible = false
        stack.isVisible = true
        back.isEnabled = true
        val page = host.layoutInflater.inflate(layout, stack, false)
        stack.addView(page)
        page.findViewById<Button>(R.id.catalogBack).apply {
            text = host.getString(R.string.catalog_back, previous)
            setOnClickListener { pop() }
        }
        return page
    }

    private fun pop() {
        if (installing || stack.childCount == 0) return
        stack.removeViewAt(stack.childCount - 1)
        if (stack.childCount > 0) {
            top.isVisible = true
            return
        }
        trackJob?.cancel()
        renderMods = null
        stack.isVisible = false
        library.isVisible = true
        back.isEnabled = false
        if (modsChanged) {
            modsChanged = false
            refreshMods()
        }
    }

    private enum class Filter { All, Available, Recommended, Installed }

    fun showMods() {
        val page = push(R.layout.studio_add_mods, "Mods")
        val grid = page.findViewById<LinearLayout>(R.id.modResults)
        val search = page.findViewById<EditText>(R.id.modQuery)
        val filters = page.findViewById<LinearLayout>(R.id.modFilters)
        val count = page.findViewById<TextView>(R.id.modCount)
        val scroll = page.findViewById<ScrollView>(R.id.modScroll)
        val feedback = page.findViewById<TextView>(R.id.modFeedback)
        val importFiles = page.findViewById<Button>(R.id.modImport)
        val up = page.findViewById<Button>(R.id.catalogBack)
        val refresh = page.findViewById<Button>(R.id.modRefresh)
        var mods: Collection<ModListing> = emptyList()
        var loading = true
        var cached = false
        val columns = (host.resources.configuration.screenWidthDp / 340).coerceIn(1, 3)
        val justAdded = mutableSetOf<String>()
        var filter = Filter.All

        fun render() {
            val ids = installed
            val query = search.text.toString()
            val results = mods.filter { mod ->
                mod.matches(query) && when (filter) {
                    Filter.All -> true
                    Filter.Available -> ids != null && mod.id !in ids
                    Filter.Installed -> ids?.contains(mod.id) == true
                    Filter.Recommended -> mod.recommended
                }
            }.sortedWith(compareBy<ModListing> { ids?.contains(it.id) == true }
                .thenByDescending { it.recommended }.thenBy { it.name.lowercase() })
            filters.children.forEachIndexed { index, view ->
                val selected = index == filter.ordinal
                val requiresStatus = Filter.entries[index] in listOf(Filter.Available, Filter.Installed)
                view.isEnabled = !requiresStatus || ids != null
                view.isSelected = selected
                view.alpha = if (view.isEnabled) 1f else 0.42f
                view.setBackgroundResource(if (selected) R.drawable.studio_selected else 0)
                (view as Button).setTextColor(Color.parseColor(if (selected) "#80F0D2" else "#ACB9CE"))
            }
            if (loading || mods.isEmpty()) {
                grid.removeAllViews()
                count.text = if (loading) "Loading mods…" else "Mods unavailable"
                if (!loading) cards.label(grid, "Check your connection and tap Refresh. You can still import local files.")
                return
            }
            count.text = if (cached) "Saved list · " + results.size else if (ids == null) "Install status unavailable" else "${results.size} of ${mods.size}  ·  1.40.8"
            cards.grid(grid, results, columns) { box, mod ->
                cards.listing(box, mod, ids?.contains(mod.id) == true || mod.id in justAdded) { button ->
                    if (installing) return@listing
                    val enabled = (listOf(importFiles, up, search, refresh) + filters.children +
                        grid.allViews.filterIsInstance<Button>()).filter { it.isEnabled }
                    enabled.forEach { it.isEnabled = false }
                    start(button, feedback, "Installing ${mod.name}…", {
                        addMod(mod.id, mod)
                        "${mod.name} installed and enabled. Restart Beat Saber."
                    }) { success ->
                        enabled.forEach { it.isEnabled = true }
                        if (success) {
                            modsChanged = true
                            justAdded.add(mod.id)
                            installed = installed?.plus(mod.id)
                        }
                    }
                }
            }
        }
        renderMods = ::render
        Filter.entries.forEach { option ->
            filters.addView(Button(host, null, android.R.attr.borderlessButtonStyle).apply {
                text = option.name
                isAllCaps = false
                textSize = 15f
                setOnClickListener {
                    filter = option
                    scroll.scrollTo(0, 0)
                    render()
                }
            })
        }
        importFiles.setOnClickListener { pop(); chooseFiles() }
        search.doAfterTextChanged { scroll.scrollTo(0, 0); render() }
        fun load(force: Boolean) {
            loading = true
            refresh.isEnabled = false
            render()
            trackJob = host.lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { LiveMods.load(host.applicationContext, force) }
                mods = result.items.values
                cached = result.cached
                loading = false
                refresh.isEnabled = true
                render()
            }
        }
        refresh.setOnClickListener { if (!installing) load(true) }
        load(false)
    }

    fun forgetMaps() = addedMaps.clear()

    private fun markAdded(file: String) {
        addedMaps.add(file)
        val button = stack.findViewWithTag<Button>(file) ?: library.findViewWithTag<Button>(file)
        with(cards) { button?.installState(true) }
    }

    fun mapActions(box: LinearLayout, item: CatalogItem, details: () -> Unit, feedback: TextView) {
        val button = cards.mapActions(box, item.file in addedMaps, details) quick@{ install ->
            if (installing) return@quick
            start(install, feedback, "Installing ${item.displayTitle}…", { item.install(this) }) { success ->
                if (success) markAdded(item.file)
            }
        }
        button.tag = item.file
    }

    fun showItem(item: CatalogItem, previous: String = item.kind.name) {
        if (installing) return
        val page = details(previous, if (item.kind == Library.Models) "BeatMods  ·  Quest" else "BeatSaver  ·  ${item.kind.name}",
            item.displayTitle, item.subtitle, item.description, item.facts)
        cards.cover(page.findViewById(R.id.detailPreview), item, true)
        val warning = when {
            item.unverified -> "BeatMods hasn't verified this model. Only install it if you trust the uploader."
            item.kind == Library.Playlists -> "Downloads all missing songs. Keep Beat Saber closed until the download finishes."
            else -> "Close Beat Saber before installing. Restart it to see your changes."
        }
        val status = page.findViewById<TextView>(R.id.detailStatus)
        status.text = warning
        val button = page.findViewById<Button>(R.id.detailDownload)
        button.setText(when (item.kind) {
            Library.Models -> R.string.catalog_model
            Library.Playlists -> R.string.catalog_playlist
            else -> R.string.catalog_install
        })
        if (item.file in addedMaps) with(cards) { button.installState(true) }
        val bar = page.findViewById<ProgressBar>(R.id.songProgress)
        val up = page.findViewById<Button>(R.id.catalogBack)
        val pause = AtomicBoolean()
        var batchActive = false
        val playlist = item.kind == Library.Playlists
        fun download() {
            if (installing) return
            up.isEnabled = false
            batchActive = playlist
            pause.set(false)
            start(button, status, "Installing ${item.displayTitle}…", {
                item.install(this, onReady = { hash ->
                    host.runOnUiThread { markAdded("$hash.zip") }
                }) { song ->
                    if (pause.get() || host.isDestroyed) throw PlaylistPaused()
                    host.runOnUiThread {
                        bar.isVisible = true
                        bar.max = song.total
                        bar.progress = song.index - 1
                        if (song.index == song.total) {
                            button.isEnabled = false
                            button.setText(R.string.catalog_installing)
                        }
                        status.text = "Song ${song.index} of ${song.total}  ·  ${song.name}"
                    }
                }
            }) { success ->
                up.isEnabled = true
                batchActive = false
                bar.isVisible = false
                if (!success && pause.get()) button.setText(R.string.catalog_resume)
                if (success && item.kind == Library.Maps) markAdded(item.file)
            }
            if (playlist) {
                button.setText(R.string.catalog_pause)
                button.isEnabled = true
                button.alpha = 1f
            }
        }
        button.setOnClickListener {
            when {
                batchActive -> {
                    pause.set(true)
                    button.isEnabled = false
                    button.setText(R.string.catalog_pausing)
                }
                installing -> return@setOnClickListener
                item.kind == Library.Maps || (playlist && pause.get()) -> download()
                else -> host.confirm("Download ${item.displayTitle}?", "$warning\n\nThis may replace an existing file.", ::download)
            }
        }
        item.playlistId?.let { tracks(page.findViewById(R.id.detailInfo), it, status) }
    }

    private fun details(previous: String, source: String, title: String, subtitle: String,
                        description: String, facts: Map<String,String>): View {
        val page = push(R.layout.studio_item_details, previous)
        page.findViewById<TextView>(R.id.detailTitle).text = title
        page.findViewById<TextView>(R.id.detailSource).text = source
        page.findViewById<TextView>(R.id.detailSubtitle).apply { text = subtitle; isVisible = subtitle.isNotBlank() }
        page.findViewById<View>(R.id.detailPreview).clipToOutline = true
        val info = page.findViewById<LinearLayout>(R.id.detailInfo)
        (info.parent as ScrollView).clipToOutline = true
        for ((key, value) in facts) {
            val line = cards.row(info)
            cards.label(cards.column(line), key, 15)
            val field = cards.column(line)
            (field.layoutParams as LinearLayout.LayoutParams).weight = 2.3f
            cards.label(field, value, 15, true, "#F4F6FF", Int.MAX_VALUE)
        }
        if (description.isNotBlank()) {
            cards.label(info, "About", 18, true, "#F4F6FF")
            cards.label(info, description, lines = Int.MAX_VALUE)
        }
        return page
    }

    private fun tracks(info: LinearLayout, id: Long, feedback: TextView) {
        cards.label(info, "Tracks", 18, true, "#F4F6FF")
        val list = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        info.addView(list, LinearLayout.LayoutParams(-1,-2))
        val more = Button(host).apply {
            isAllCaps = false
            setBackgroundResource(R.drawable.studio_tile)
            info.addView(this, LinearLayout.LayoutParams(-1,-2))
        }
        var page = 0
        val seen = mutableSetOf<String>()
        fun load() {
            more.setText(R.string.catalog_loading)
            more.isEnabled = false
            trackJob = host.lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { QuestCatalog.tracks(id, page) } }
                result.onSuccess { batch ->
                    val fresh = batch.items.filter { seen.add(it.file) }
                    for (map in fresh) {
                        val number = list.childCount + 1
                        val line = cards.row(list)
                        val title = cards.column(line)
                        cards.label(title,"$number   ${map.displayTitle}",16,true,"#F4F6FF",2)
                        cards.label(title,map.subtitle,14,lines=1)
                        title.setOnClickListener { showItem(map, "Playlist") }
                        cards.installButton(line, map.file in addedMaps) { button ->
                            if (!installing) start(button, feedback, "Installing ${map.displayTitle}…", { map.install(this) }) {
                                if (it) markAdded(map.file)
                            }
                        }.tag = map.file
                    }
                    page++
                    more.isVisible = batch.total == null || seen.size < batch.total || seen.isEmpty()
                    more.isEnabled = fresh.isNotEmpty()
                    more.text = when {
                        seen.isEmpty() -> "No published maps found"
                        fresh.isEmpty() -> "End of playlist"
                        else -> "Load more tracks"
                    }
                }.onFailure {
                    more.isEnabled = true
                    more.setText(R.string.catalog_retry)
                }
            }
        }
        more.setOnClickListener { load() }
        load()
    }

    private fun start(button: Button, feedback: TextView, label: String, operation: QuestAgent.() -> String,
                      finished: (Boolean) -> Unit) {
        installing = true
        back.isEnabled = true
        button.isEnabled = false
        button.alpha = 0.55f
        button.setText(R.string.catalog_installing)
        feedback.isVisible = true
        feedback.text = label
        host.installFromCatalog(label, operation) { message, success ->
            installing = false
            back.isEnabled = stack.childCount > 0
            feedback.text = message
            button.isEnabled = !success
            button.alpha = if (success) 0.55f else 1f
            button.setText(if (success) R.string.catalog_installed else R.string.catalog_try_again)
            finished(success)
        }
    }
}
