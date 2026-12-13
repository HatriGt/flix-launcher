package com.flix.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Flix Launcher's settings, full screen over the blurred home. A search box sits at the
 * top and finds any setting by name, by what it does or by everyday words ("sound",
 * "screensaver", "english"). Below it, sections sit in a rail on the left and their
 * options in grouped cards on the right, each with its own line icon. Every change
 * applies to the home screen behind as it is made.
 */
class SettingsActivity : Activity() {
    private val dp by lazy { resources.displayMetrics.density }
    private lateinit var root: View
    private lateinit var repo: AppRepository
    private lateinit var rail: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var search: EditText
    private lateinit var searchBox: LinearLayout
    private var sectionIndex = 0
    private var created = false

    private val query get() = search.text.toString().trim()
    private val searching get() = query.isNotEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NuvioApps.load(this)
        repo = AppRepository(this)
        blurBehind()
        val top = topBar() // first: the rail reads the search box

        rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(40), px(6), px(16), px(28))
        }
        SECTIONS.forEachIndexed { i, s -> rail.addView(railItem(i, s)) }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(4), px(48), px(40))
            clipChildren = false
            clipToPadding = false
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            clipChildren = false
            addView(content)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(rail, LinearLayout.LayoutParams(px(268), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF2140A0C.toInt(), 0xF50A0A0C.toInt(), 0xF7080809.toInt()))
            addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(96)))
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        root.alpha = 0f
        root.animate().alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        showSection(0, stagger = true)
        rail.getChildAt(0)?.post { rail.getChildAt(0)?.requestFocus() }
    }

    /** Blurs the home screen behind where the TV supports it, and dims it otherwise. */
    private fun blurBehind() {
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.5f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = px(48) }
            window.setDimAmount(0.3f)
        }
    }

    /**
     * Up/Down stays inside the pane it started in, except that going up off the top of
     * either pane reaches the search box, and down from the search box goes back in.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_UP)) {
            val focused = currentFocus
            if (focused === search) {
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) intoContentOrRail()
                return true
            }
            if (focused != null) {
                val pane = if (isInside(focused, rail)) rail else if (isInside(focused, content)) content else null
                val next = focused.focusSearch(if (code == KeyEvent.KEYCODE_DPAD_DOWN) View.FOCUS_DOWN else View.FOCUS_UP)
                if (pane != null && (next == null || !isInside(next, pane))) {
                    if (code == KeyEvent.KEYCODE_DPAD_UP) search.requestFocus()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun intoContentOrRail() {
        val target = if (searching) firstFocusable(content) else rail.getChildAt(sectionIndex)
        (target ?: rail.getChildAt(sectionIndex))?.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Back clears a search first, then closes.
        if (searching) {
            search.setText("")
            rail.getChildAt(sectionIndex)?.requestFocus()
        } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun isInside(view: View, ancestor: View): Boolean {
        var v: View? = view
        while (v != null) {
            if (v === ancestor) return true
            v = v.parent as? View
        }
        return false
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingSection = -1

    /** Where focus was when another screen opened on top, so coming back lands on the same row. */
    private var focusBeforePause = -1

    override fun onPause() {
        super.onPause()
        focusBeforePause = currentFocus?.let { focusables(content).indexOf(it) } ?: -1
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the Nuvio or rows screens: their summary cards may have changed.
        if (created) {
            // Rebuilt in place, with no rise-in, at the same scroll and focus, so coming back
            // doesn't flicker; only the account and rows cards can have changed.
            val y = scroll.scrollY
            refresh(animate = false)
            focusables(content).getOrNull(focusBeforePause)?.requestFocus()
            scroll.post { scroll.scrollTo(0, y) }
        }
        created = true
    }

    private fun focusables(group: ViewGroup): List<View> = buildList {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.isFocusable) add(child) else if (child is ViewGroup) addAll(focusables(child))
        }
    }

    private fun refresh(animate: Boolean = true) = if (searching) showResults(query, animate) else showSection(sectionIndex, stagger = false, animate = animate)

    // ---- Top bar ----

    /** The FLIX wordmark and "Settings" on the left; the search box on the right. */
    private fun topBar(): View {
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "FLIX"
                textSize = 26f
                letterSpacing = -0.02f
                setTextColor(RED)
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            })
            addView(View(context).apply { setBackgroundColor(0x33FFFFFF) },
                LinearLayout.LayoutParams(px(1), px(22)).apply { marginStart = px(16); marginEnd = px(16) })
            addView(text("Settings", 20f, alpha = 0.9f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        }
        return FrameLayout(this).apply {
            setPadding(px(54), px(26), px(48), px(14))
            clipToPadding = false // the focused search box grows a little past its slot
            clipChildren = false
            addView(brand, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            addView(searchBox(), FrameLayout.LayoutParams(px(400), px(48), Gravity.END or Gravity.CENTER_VERTICAL))
        }
    }

    /**
     * A pill that turns white when focused, like the search on streaming apps. OK opens
     * the keyboard; results update with every letter.
     */
    private fun searchBox(): View {
        val icon = ImageView(this).apply { setImageResource(R.drawable.ic_o_search); setColorFilter(0xB3FFFFFF.toInt()) }
        search = EditText(this).apply {
            hint = "Search settings"
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(0x8CFFFFFF.toInt())
            background = null
            isSingleLine = true
            setPadding(0, 0, 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); intoContentOrRail(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    repaintRail()
                    typeHint.visibility = if (searching) View.GONE else View.VISIBLE
                    refresh()
                }
            })
        }
        typeHint = text("OK to type", 11f, alpha = 0.55f)
        val bg = GradientDrawable().apply { cornerRadius = 24 * dp; setColor(0x14FFFFFF); setStroke(px(1), 0x24FFFFFF) }
        searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(px(18), 0, px(18), 0)
            addView(icon, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(12) })
            addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(typeHint)
        }
        search.setOnFocusChangeListener { _, has ->
            bg.setColor(if (has) Color.WHITE else 0x14FFFFFF)
            bg.setStroke(px(1), if (has) Color.WHITE else 0x24FFFFFF)
            search.setTextColor(if (has) INK else Color.WHITE)
            search.setHintTextColor(if (has) 0x99141414.toInt() else 0x8CFFFFFF.toInt())
            icon.setColorFilter(if (has) INK else 0xB3FFFFFF.toInt())
            typeHint.setTextColor(if (has) INK else Color.WHITE)
            searchBox.animate().scaleX(if (has) 1.03f else 1f).scaleY(if (has) 1.03f else 1f).setDuration(160).start()
            if (!has) hideKeyboard()
        }
        return searchBox
    }

    private lateinit var typeHint: TextView

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
    }

    // ---- Rail ----

    private fun railItem(index: Int, section: Section): View {
        val icon = ImageView(this).apply { setImageResource(section.icon) }
        val label = text(section.title, 15f)
        val bar = View(this).apply { background = GradientDrawable().apply { cornerRadius = 2 * dp; setColor(RED) } }
        val bg = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(Color.TRANSPARENT) }
        return FrameLayout(this).apply {
            isFocusable = true
            background = bg
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(50)).apply { topMargin = px(4) }
            addView(bar, FrameLayout.LayoutParams(px(3), px(20), Gravity.START or Gravity.CENTER_VERTICAL))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16), 0, px(12), 0)
                addView(icon, LinearLayout.LayoutParams(px(22), px(22)))
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(16) })
            })
            // Focused: a white pill with dark text. Selected: a red bar. Others: dimmed.
            fun paint(focused: Boolean) {
                val selected = sectionIndex == index && !searching
                bg.setColor(if (focused) Color.WHITE else Color.TRANSPARENT)
                val ink = if (focused) INK else Color.WHITE
                label.setTextColor(ink)
                icon.setColorFilter(ink)
                label.alpha = if (focused || selected) 1f else 0.62f
                icon.alpha = label.alpha
                label.typeface = Typeface.create(if (focused || selected) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
                bar.visibility = if (selected && !focused) View.VISIBLE else View.INVISIBLE
            }
            tag = ::paint
            setOnFocusChangeListener { v, has ->
                v.animate().scaleX(if (has) 1.03f else 1f).scaleY(if (has) 1.03f else 1f).setDuration(160).start()
                if (has && (sectionIndex != index || searching)) {
                    if (searching) {
                        // Moving into the sections ends a search.
                        sectionIndex = index
                        search.setText("")
                    } else {
                        // Wait for the rail to settle before rebuilding, so scrolling through sections stays smooth.
                        pendingSection = index
                        main.removeCallbacksAndMessages(null)
                        main.postDelayed({ if (pendingSection == index) showSection(index, stagger = false) }, 140)
                    }
                }
                repaintRail()
                paint(has)
            }
            setOnClickListener { firstFocusable(content)?.requestFocus() }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    firstFocusable(content)?.requestFocus(); true
                } else false
            }
            paint(false)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun repaintRail() {
        for (i in SECTIONS.indices) {
            val item = rail.getChildAt(i)
            (item.tag as? (Boolean) -> Unit)?.invoke(item.isFocused)
        }
    }

    // ---- Catalogue ----

    /** One searchable setting: where it lives, the words it answers to, and how to draw it. */
    private class Entry(val section: Int, val group: String?, val words: String, val rows: (() -> List<View>)? = null, val build: (() -> View)? = null) {
        fun views() = rows?.invoke() ?: listOf(build!!())
    }

    /** Every setting and action, in the order they appear. Built fresh so account cards stay current. */
    private fun catalogue(): List<Entry> = buildList {
        fun opt(s: Int, group: String?, o: FlixSettings.Option, icon: Int, extra: String = "") =
            add(Entry(s, group, listOfNotNull(o.title, o.summary, extra, SECTIONS[s].title, o.choices.joinToString(" ") { it.second }).joinToString(" ")) { optionRow(o, icon) })
        fun act(s: Int, group: String?, title: String, sub: String, icon: Int, extra: String, onClick: () -> Unit) =
            add(Entry(s, group, "$title $sub $extra ${SECTIONS[s].title}") { actionRow(title, sub, icon, onClick) })

        // Home screen
        act(0, "When you press Home", "Home button", HomeButton.describe(this@SettingsActivity), R.drawable.ic_s_home,
            "home key button remote accessibility default launcher blocked not working fix") {
            if (HomeButton.works(this@SettingsActivity)) toast("Home already opens Flix") else HomeButton.fix(this@SettingsActivity)
        }
        opt(0, "When you press Home", FlixSettings.HOME_FOCUS, R.drawable.ic_o_resume, "home button start focus resume continue watching apps first")
        add(Entry(0, "Look", "theme colour color style glass cinema midnight minimal dark apple netflix look") { themePicker() })
        opt(0, "App tiles", FlixSettings.ICON_SHAPE, R.drawable.ic_o_shape, "icons round square")
        opt(0, "App tiles", FlixSettings.ICON_SIZE, R.drawable.ic_o_size, "icons big bigger smaller")
        opt(0, "App tiles", FlixSettings.LABELS, R.drawable.ic_o_text, "names titles text")
        opt(0, "App tiles", FlixSettings.GLOW, R.drawable.ic_o_glow, "light colour color shine")
        opt(0, "App tiles", FlixSettings.MOTION, R.drawable.ic_o_motion, "animation bounce speed")
        opt(0, "All apps", FlixSettings.ALL_APPS, R.drawable.ic_o_grid, "every app list")
        opt(0, "All apps", FlixSettings.ALL_APPS_TILE, R.drawable.ic_o_tile_plus, "every app button")
        act(0, "All apps", "Hidden apps", "Bring back apps you hid from All apps", R.drawable.ic_o_eye, "unhide restore show") { showHiddenApps() }
        act(0, "All apps", "Reset favourites order", "Nuvio, TiviMate and YouTube first", R.drawable.ic_o_reset, "sort order arrange") {
            repo.resetOrder(); applyToHome(appsOnly = true); toast("Favourites order reset")
        }

        // Movies & shows
        add(Entry(1, null, "Nuvio account sign in login profile continue watching") { nuvioCard() })
        act(1, null, "Nuvio app", nuvioAppSummary(), R.drawable.ic_o_tv, "nuvio fork app choose which player plus mod") { pickNuvioApp() }
        NuvioAccount.profile(this@SettingsActivity)?.takeIf { NuvioAccount.isSignedIn(this@SettingsActivity) }?.let { profile ->
            add(Entry(1, null, "profile picture avatar face image photo cartoon character") { pictureRow(profile) })
        }
        add(Entry(1, null, "Addons rows catalogues order choose") { rowsCard() })
        opt(1, "On the home screen", FlixSettings.SUGGESTIONS, R.drawable.ic_o_rows, "films movies series")
        if (LiveTv.installed(this@SettingsActivity)) opt(1, "On the home screen", FlixSettings.LIVE_TV, R.drawable.ic_o_tv, "live tv channels iptv nuvio+iptv guide epg")
        opt(1, "On the home screen", FlixSettings.BILLBOARD, R.drawable.ic_o_layers, "carousel billboard banner featured hero slideshow poster")
        opt(1, "On the home screen", FlixSettings.CONTINUE_WATCHING, R.drawable.ic_o_resume, "resume progress")
        opt(1, "On the home screen", FlixSettings.TOP_TEN, R.drawable.ic_o_rank, "top 10 english popular tamil")
        opt(1, "On the home screen", FlixSettings.GENRE, R.drawable.ic_o_filter, "category type")
        opt(1, "Previews", FlixSettings.TRAILERS, R.drawable.ic_o_play, "video preview autoplay")
        opt(1, "Previews", FlixSettings.TRAILER_DELAY, R.drawable.ic_o_clock, "trailer wait delay time seconds slow fast")
        opt(1, "Previews", FlixSettings.TRAILER_SOUND, R.drawable.ic_o_sound, "audio volume mute loud")
        opt(1, "Previews", FlixSettings.BACKDROP, R.drawable.ic_o_image, "artwork background picture")
        opt(1, "Look", FlixSettings.POSTER_SIZE, R.drawable.ic_o_poster, "big bigger smaller tiles")
        opt(1, "Look", FlixSettings.RATING_BADGE, R.drawable.ic_o_rank, "imdb score stars rpdb badge")
        opt(1, "Look", FlixSettings.TYPE_TABS, R.drawable.ic_o_rows, "menu top bar movies shows series hide")
        act(1, "Look", "Show hidden titles", "Bring back titles you hid from rows", R.drawable.ic_o_eye, "unhide restore films movies") {
            Catalog.clearHiddenTitles(this@SettingsActivity); applyToHome(); toast("Hidden titles are back")
        }

        // Clock & weather
        opt(2, "Clock", FlixSettings.CLOCK_STYLE, R.drawable.ic_o_text, "time font look")
        opt(2, "Clock", FlixSettings.CLOCK_FORMAT, R.drawable.ic_o_clock, "time am pm 24 12 hour")
        opt(2, "Clock", FlixSettings.GREETING, R.drawable.ic_o_chat, "hello good morning evening")
        opt(2, "Clock", FlixSettings.DATE, R.drawable.ic_o_calendar, "day month today")
        opt(2, "Weather", FlixSettings.WEATHER, R.drawable.ic_o_sun, "forecast rain temperature")
        val city = FlixSettings.weatherCity(this@SettingsActivity)
        act(2, "Weather", "Weather city", city.ifEmpty { "Automatic, from your internet connection" },
            R.drawable.ic_o_pin, "location place town city weather wrong") { askWeatherCity() }
        opt(2, "Weather", FlixSettings.UNITS, R.drawable.ic_o_thermo, "celsius fahrenheit degrees")

        // Wallpaper
        for ((group, words) in listOf(
            "Photos" to "background wallpaper photo picture nature city cities bing scenery",
            "Aerial video" to "background wallpaper video aerial apple fire tv ocean sea space earth art landscapes cities scenery",
            "Plain" to "background wallpaper plain dark black none",
        )) add(Entry(3, group, words, rows = { wallpaperRows(group) }))
        opt(3, "Picture", FlixSettings.DIM, R.drawable.ic_o_contrast, "dark bright brightness")
        opt(3, "Picture", FlixSettings.SHUFFLE, R.drawable.ic_o_shuffle, "random change")
        opt(3, "Picture", FlixSettings.SCENE_NAME, R.drawable.ic_o_pin, "caption place location title")
        opt(3, "When the TV is idle", FlixSettings.IDLE, R.drawable.ic_o_moon, "screensaver sleep inactive timeout")

        // Backup & restore
        act(4, "Backup & restore", "Back up settings", backupSummary(), R.drawable.ic_o_layers, "backup save export copy keep") { backUp() }
        act(4, "Backup & restore", "Restore settings", "Bring back settings from a backup", R.drawable.ic_o_reset, "restore import load recover backup") { pickBackup() }

        // About
        add(Entry(4, null, "about version app flix launcher") { infoRow("Flix Launcher ${version()}", "A home screen made for watching. Free, open source, no ads", R.drawable.ic_s_info) })
        val update = Updater.ready(this@SettingsActivity)
        act(4, "Updates", if (update != null) "Update to ${update.version}" else "Check for updates",
            if (update != null) "Downloaded. Installs now; Flix reopens by itself" else "Flix updates itself when the TV is idle",
            R.drawable.ic_o_reset, "update upgrade new version download install release") { updateNow() }
        act(4, "Help", "Report a problem", "Scan a code with your phone to send a bug report", R.drawable.ic_o_phone,
            "bug issue problem help feedback broken crash support logs") { Report.show(this@SettingsActivity) }
        add(Entry(4, null, "about tv device model") { infoRow("This TV", "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}", R.drawable.ic_o_tv) })
    }

    private fun version() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "1.0"

    // ---- Content ----

    private fun header(title: String, blurb: String) {
        content.addView(text(title, 28f, bold = true).apply { setPadding(px(10), 0, 0, 0) })
        content.addView(text(blurb, 13f, alpha = 0.55f).apply { setPadding(px(10), px(4), 0, px(10)) })
    }

    private fun showSection(index: Int, stagger: Boolean, animate: Boolean = true) {
        sectionIndex = index
        checkMarks.clear()
        content.removeAllViews()
        val section = SECTIONS[index]
        updateBanner()
        header(section.title, section.blurb)
        catalogue().filter { it.section == index }.groupBy { it.group }.forEach { (caption, entries) ->
            group(caption, entries.flatMap { it.views() })
        }
        repaintRail()
        if (animate) rise(stagger)
        scroll.scrollTo(0, 0)
    }

    /** Everything whose words contain every word typed, grouped by the section it lives in. */
    private fun showResults(q: String, animate: Boolean = true) {
        checkMarks.clear()
        content.removeAllViews()
        val terms = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val found = catalogue().filter { e -> val w = e.words.lowercase(); terms.all { it in w } }
        if (found.isEmpty()) {
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, px(70), 0, 0)
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_o_search); alpha = 0.3f }, LinearLayout.LayoutParams(px(44), px(44)))
                addView(text("Nothing matches “$q”", 18f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, px(18), 0, px(6)) })
                addView(text("Try words like trailer, clock, sound or wallpaper", 13f, alpha = 0.5f).apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            header("Results", if (found.size == 1) "1 setting matches “$q”" else "${found.size} settings match “$q”")
            found.groupBy { it.section }.forEach { (s, entries) -> group(SECTIONS[s].title, entries.flatMap { it.views() }) }
        }
        if (animate) rise(stagger = false)
        scroll.scrollTo(0, 0)
    }

    /** Cards rise in one after another. */
    private fun rise(stagger: Boolean) {
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            child.alpha = 0f
            child.translationY = (if (stagger) 14 else 4) * dp
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(if (stagger) i * 35L else 0L)
                .setDuration(if (stagger) 320 else 160)
                .setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    /** A rounded card holding rows separated by hairlines, with an optional caption above. */
    private fun group(caption: String?, rows: List<View>) {
        if (caption != null) content.addView(text(caption.uppercase(), 11f, bold = true, alpha = 0.45f).apply {
            letterSpacing = 0.14f
            setPadding(px(12), px(20), 0, px(8))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 18 * dp; setColor(0x0FFFFFFF); setStroke(px(1), 0x0DFFFFFF) }
            setPadding(px(4), px(4), px(4), px(4))
            clipChildren = false
            clipToPadding = false // focused wallpaper tiles grow past the edge
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (caption == null) px(12) else 0
            }
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(0x12FFFFFF) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply { marginStart = px(66); marginEnd = px(16) })
            card.addView(row)
        }
        content.addView(card)
    }

    /** How a row draws its focus: its background, and the icon tile that turns red. */
    private class Look(val bg: GradientDrawable, val tile: GradientDrawable?)

    private fun rowShell(tile: GradientDrawable? = null): LinearLayout {
        val bg = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(Color.TRANSPARENT) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            background = bg
            setPadding(px(12), px(10), px(16), px(10))
            minimumHeight = px(60)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            tag = Look(bg, tile)
        }
    }

    private fun focusRow(row: View, has: Boolean) {
        val look = row.tag as Look
        look.bg.setColor(if (has) 0x24FFFFFF else Color.TRANSPARENT)
        look.bg.setStroke(px(1), if (has) 0x33FFFFFF else Color.TRANSPARENT)
        look.tile?.setColor(Color.TRANSPARENT)
    }

    /** A line icon in a fixed-size slot so rows line up; deliberately no tile or box behind it. */
    private fun iconTile(iconRes: Int): Pair<View, GradientDrawable> {
        // A bare line icon: no tile behind it, focused or not (the row itself lights up).
        val bg = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
        val view = FrameLayout(this).apply {
            background = bg
            addView(ImageView(context).apply { setImageResource(iconRes); alpha = 0.92f },
                FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER))
        }
        return view to bg
    }

    private fun iconRow(iconRes: Int): LinearLayout {
        val (tile, bg) = iconTile(iconRes)
        return rowShell(bg).apply { addView(tile, LinearLayout.LayoutParams(px(38), px(38)).apply { marginEnd = px(16) }) }
    }

    private fun textBlock(title: String, subtitle: String?): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 15f))
        subtitle?.let { addView(text(it, 12f, alpha = 0.52f).apply { setPadding(0, px(2), 0, 0) }) }
    }

    private fun isToggle(option: FlixSettings.Option) = option.choices.map { it.first } == listOf("on", "off")

    private fun optionRow(option: FlixSettings.Option, iconRes: Int): View {
        val row = iconRow(iconRes)
        row.addView(textBlock(option.title, option.summary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val ids = option.choices.map { it.first }
        val toggle = isToggle(option)
        val segmented = !toggle && ids.size <= 3 && option.choices.sumOf { it.second.length } <= 30
        val switch = if (toggle) PillSwitch().also { row.addView(it.view) } else null
        val segments = if (segmented) Segments(option).also { row.addView(it.view) } else null
        val value = if (!toggle && !segmented) Stepper(option).also { row.addView(it.view) } else null

        fun refresh(animate: Boolean) {
            val id = FlixSettings.get(this, option)
            switch?.set(id == "on", animate)
            segments?.select(id, animate)
            value?.set(option.label(id), row.isFocused, ids.indexOf(id), ids.size)
        }
        fun step(delta: Int) {
            val index = ids.indexOf(FlixSettings.get(this, option))
            val next = if (segmented) (index + delta).coerceIn(0, ids.lastIndex) else (index + delta + ids.size) % ids.size
            if (next == index) return
            FlixSettings.set(this, option, ids[next])
            refresh(animate = true)
            value?.nudge(delta)
            applyToHome()
        }
        // Steps happen on key down: the OK press that opened this screen ends here as a key up.
        row.setOnKeyListener { _, keyCode, event ->
            val select = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
            when {
                event.action != KeyEvent.ACTION_DOWN -> select
                select -> { if (segmented) step(if (ids.indexOf(FlixSettings.get(this, option)) == ids.lastIndex) -ids.size else 1) else step(1); true }
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> { if (!toggle) step(1); true }
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val atStart = toggle || (segmented && ids.indexOf(FlixSettings.get(this, option)) == 0)
                    if (atStart) rail.getChildAt(sectionIndex)?.requestFocus() else step(-1); true
                }
                else -> false
            }
        }
        row.setOnFocusChangeListener { v, has -> focusRow(v, has); refresh(animate = false) }
        refresh(animate = false)
        return row
    }

    /**
     * Themes as four small home screens, each drawn in its own colours, so the choice is made
     * by looking rather than by name. OK picks one; home switches to it when Settings closes.
     */
    private fun themePicker(): View {
        val option = FlixSettings.THEME
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(12), px(12), px(12))
            clipChildren = false
            clipToPadding = false
        }
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val (tile, _) = iconTile(R.drawable.ic_o_contrast)
            addView(tile, LinearLayout.LayoutParams(px(38), px(38)).apply { marginEnd = px(16) })
            addView(textBlock(option.title, "How the home screen looks. It changes when you close Settings"))
        })
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, px(14), 0, px(6))
        }
        val marks = mutableListOf<Pair<String, (Boolean) -> Unit>>()
        option.choices.forEachIndexed { i, (id, label) ->
            val ring = GradientDrawable().apply { cornerRadius = 16 * dp; setColor(Color.TRANSPARENT) }
            val name = text(label, 13f)
            val state = text("", 11f, alpha = 0.6f)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                background = ring
                setPadding(px(7), px(7), px(7), px(9))
                addView(ThemePreview(context, com.flix.launcher.Look.named(id)), LinearLayout.LayoutParams(-1, px(92)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(4), px(8), px(4), 0)
                    addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(state)
                })
            }
            fun paint() {
                val chosen = FlixSettings.get(this, option) == id
                val focused = card.isFocused
                ring.setColor(if (focused) 0x24FFFFFF else Color.TRANSPARENT)
                ring.setStroke(px(2), when { focused -> Color.WHITE; chosen -> 0x66FFFFFF; else -> Color.TRANSPARENT })
                state.text = if (chosen) "✓ In use" else ""
                name.alpha = if (chosen || focused) 1f else 0.7f
            }
            marks += id to { _: Boolean -> paint() }
            card.setOnFocusChangeListener { v, has ->
                paint()
                v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(140).start()
            }
            card.setOnClickListener {
                if (FlixSettings.get(this, option) == id) return@setOnClickListener
                FlixSettings.set(this, option, id)
                marks.forEach { it.second(true) }
                applyToHome()
            }
            if (i == 0) card.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
            }
            paint()
            strip.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = px(10) })
        }
        box.addView(strip)
        return box
    }

    private fun actionRow(title: String, subtitle: String, iconRes: Int, onClick: () -> Unit): View {
        val row = iconRow(iconRes)
        row.addView(textBlock(title, subtitle), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(chevron())
        row.setOnFocusChangeListener { v, has -> focusRow(v, has) }
        row.setOnClickListener { onClick() }
        row.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
        }
        return row
    }

    /** A plain fact, focusable so the remote can reach it. */
    private fun infoRow(title: String, subtitle: String, iconRes: Int): View {
        val row = iconRow(iconRes)
        row.addView(textBlock(title, subtitle), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnFocusChangeListener { v, has -> focusRow(v, has) }
        row.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
        }
        return row
    }

    private fun chevron() = ImageView(this).apply {
        setImageResource(R.drawable.ic_o_chevron)
        alpha = 0.45f
        layoutParams = LinearLayout.LayoutParams(px(18), px(18)).apply { marginStart = px(12) }
    }

    // ---- Wallpaper picker ----

    /** One background: its name, what it shows, and a real frame from it, shipped in the app. */
    private class Wall(val title: String, val about: String, val preview: Int?, val from: Int, val to: Int)

    private val WALLS = mapOf(
        "nature" to Wall("Nature", "A new Bing photo every minute: forests, peaks and coasts", R.drawable.wall_nature, 0xFF1F5130.toInt(), 0xFF0B1F14.toInt()),
        "cities" to Wall("Cities", "Skylines and landmarks from the same Bing archive", R.drawable.wall_cities, 0xFF5A3A1A.toInt(), 0xFF171019.toInt()),
        "video" to Wall("Everything", "All 270 aerial films, shuffled", R.drawable.wall_video, 0xFF8A0B12.toInt(), 0xFF1A0507.toInt()),
        "v_nature" to Wall("Landscapes", "Mountains, deserts and islands from above", R.drawable.wall_v_nature, 0xFF3E5A22.toInt(), 0xFF121A0B.toInt()),
        "v_sea" to Wall("Oceans", "Waves, reefs and dolphins", R.drawable.wall_v_sea, 0xFF0E4E68.toInt(), 0xFF06141E.toInt()),
        "v_city" to Wall("Cities", "Flying over Dubai, Hong Kong and San Francisco", R.drawable.wall_v_city, 0xFF2B3566.toInt(), 0xFF0B0E1F.toInt()),
        "v_space" to Wall("Earth from space", "Filmed from the International Space Station", R.drawable.wall_v_space, 0xFF1A1F4A.toInt(), 0xFF020308.toInt()),
        "v_art" to Wall("Colour art", "Slow abstract colour from Fire TV", R.drawable.wall_v_art, 0xFF8E2A7A.toInt(), 0xFF1E0A4A.toInt()),
        "wildlife" to Wall("Wildlife", "Animals in the wild, from foxes to whales", R.drawable.wall_wildlife, 0xFF6B4A1E.toInt(), 0xFF1A1206.toInt()),
        "beaches" to Wall("Beaches & islands", "Coves, atolls and turquoise water", R.drawable.wall_beaches, 0xFF0F6B78.toInt(), 0xFF051A1F.toInt()),
        "winter" to Wall("Winter", "Snow, ice and frozen lakes", R.drawable.wall_winter, 0xFF5E7A99.toInt(), 0xFF0E1622.toInt()),
        "deserts" to Wall("Deserts & canyons", "Dunes, mesas and red rock", R.drawable.wall_deserts, 0xFF9A4E1E.toInt(), 0xFF1F0E05.toInt()),
        "flowers" to Wall("Flowers", "Tulip fields, lavender and blossom", R.drawable.wall_flowers, 0xFF8E3A6B.toInt(), 0xFF1E0A16.toInt()),
        "night" to Wall("Night sky", "Auroras, the Milky Way and moonrise", R.drawable.wall_night, 0xFF2A2F6E.toInt(), 0xFF05060F.toInt()),
        "castles" to Wall("Castles & temples", "Palaces, cathedrals and ancient temples", R.drawable.wall_castles, 0xFF6E5A2E.toInt(), 0xFF171207.toInt()),
        "v_underwater" to Wall("Underwater", "Reefs, kelp forests, jellyfish and dolphins", R.drawable.wall_v_underwater, 0xFF0A4F7A.toInt(), 0xFF02121F.toInt()),
        "v_beaches" to Wall("Beaches", "Coasts and clear water from above", R.drawable.wall_v_beaches, 0xFF1A7A84.toInt(), 0xFF061A1D.toInt()),
        "v_wildlife" to Wall("Wildlife", "Elephants, savannah herds and sea life", R.drawable.wall_v_wildlife, 0xFF6A5A22.toInt(), 0xFF171306.toInt()),
        "v_snow" to Wall("Snow & aurora", "Iceland, Greenland, the Himalayas and northern lights", R.drawable.wall_v_snow, 0xFF3E6E8E.toInt(), 0xFF07121A.toInt()),
        "v_deserts" to Wall("Deserts", "Dunes, canyons and Monument Valley", R.drawable.wall_v_deserts, 0xFF9A5A22.toInt(), 0xFF1F1006.toInt()),
        "v_nightsky" to Wall("Night sky", "Stars, the galaxy and Earth at night", R.drawable.wall_v_nightsky, 0xFF2A225E.toInt(), 0xFF040312.toInt()),
        "v_fireplace" to Wall("Fireplace", "A warm fire crackling on your TV", R.drawable.wall_v_fireplace, 0xFFA03A12.toInt(), 0xFF200A04.toInt()),
        "v_calm" to Wall("Calm colour", "Slow gradients and light leaks to relax to", R.drawable.wall_v_calm, 0xFF7A3A8E.toInt(), 0xFF180A22.toInt()),
        "films" to Wall("Blockbusters", "Backdrops of the most popular films", R.drawable.wall_movies, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "films_scifi" to Wall("Sci-fi films", "Backdrops of the best-rated science fiction", R.drawable.wall_scifi, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "films_action" to Wall("Action films", "Backdrops of the best-rated action films", R.drawable.wall_movies, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "films_animation" to Wall("Animated films", "Backdrops of the best-rated animation", R.drawable.wall_movies, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "films_fantasy" to Wall("Fantasy films", "Backdrops of the best-rated fantasy", R.drawable.wall_castles, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "films_horror" to Wall("Horror films", "Backdrops of the best-rated horror", R.drawable.wall_night, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "v_films" to Wall("Open movies", "Sintel, Tears of Steel and Elephants Dream", R.drawable.wall_movies, 0xFF5A1414.toInt(), 0xFF140404.toInt()),
        "scifi" to Wall("Sci-fi art", "Spaceships, alien worlds and cyberpunk cities", R.drawable.wall_scifi, 0xFF1A3A6E.toInt(), 0xFF050A18.toInt()),
        "gaming" to Wall("Gaming art", "The best-loved game wallpapers", R.drawable.wall_gaming, 0xFF4A1A6E.toInt(), 0xFF0E0418.toInt()),
        "v_scifi" to Wall("Deep space", "Hubble and Webb flying through nebulae and galaxies", R.drawable.wall_v_scifi, 0xFF2A1A5E.toInt(), 0xFF05030F.toInt()),
        "v_gaming" to Wall("Game trailers", "Trailers for the biggest games, playing quietly", R.drawable.wall_v_gaming, 0xFF1E3A5A.toInt(), 0xFF050C16.toInt()),
        "gradient" to Wall("Plain dark", "No picture at all; the lightest on the TV", null, 0xFF2A2A2E.toInt(), 0xFF0A0A0C.toInt()),
    )

    /** The backgrounds as a list in three groups, each row with its preview and a check on the one in use. */
    private fun wallpaperRows(group: String): List<View> {
        val option = FlixSettings.WALLPAPER
        val ids = when (group) {
            "Photos" -> listOf("films", "films_scifi", "films_action", "films_animation", "films_fantasy", "films_horror", "nature", "cities", "wildlife", "beaches", "winter", "deserts", "flowers", "night", "castles", "scifi", "gaming")
            "Aerial video" -> listOf("video", "v_nature", "v_sea", "v_underwater", "v_beaches", "v_wildlife", "v_snow",
                "v_deserts", "v_city", "v_space", "v_scifi", "v_nightsky", "v_gaming", "v_films", "v_fireplace", "v_calm", "v_art")
            else -> listOf("gradient")
        }
        return ids.map { id ->
            val wall = WALLS.getValue(id)
            val row = rowShell().apply { setPadding(px(10), px(8), px(16), px(8)) }
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(wall.from, wall.to)).apply { cornerRadius = 9 * dp }
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                clipToOutline = true
            }
            // Bundled, ~5 KB each: they show at once, offline too.
            wall.preview?.let { thumb.setImageResource(it) }
            row.addView(thumb, LinearLayout.LayoutParams(px(112), px(63)).apply { marginEnd = px(16) })
            row.addView(textBlock(wall.title, wall.about), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val check = FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_check) }, FrameLayout.LayoutParams(px(14), px(14), Gravity.CENTER))
            }
            row.addView(check, LinearLayout.LayoutParams(px(24), px(24)).apply { marginStart = px(12) })
            fun mark() { check.visibility = if (FlixSettings.get(this, option) == id) View.VISIBLE else View.INVISIBLE }
            mark()
            row.tag = Look(row.tag.let { (it as Look).bg }, null)
            row.setOnFocusChangeListener { v, has -> focusRow(v, has) }
            row.setOnClickListener {
                FlixSettings.set(this, option, id)
                // Every row's check follows the choice.
                content.post { refreshChecks() }
                applyToHome()
            }
            row.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
            }
            checkMarks += { mark() }
            row
        }
    }

    private val checkMarks = ArrayList<() -> Unit>()

    private fun refreshChecks() = checkMarks.forEach { it() }

    // ---- Movies & shows cards ----

    private fun nuvioCard(): View {
        val signedIn = NuvioAccount.isSignedIn(this)
        val profile = NuvioAccount.profile(this)?.name
        val logo = runCatching { packageManager.getApplicationIcon(MainActivity.findNuvio(packageManager)) }.getOrNull()
        // Nuvio's mark on its own, its icon's dark square cut away; never in a box.
        val art = if (logo != null) FrameLayout(this).apply {
            addView(ImageView(context).apply { setImageDrawable(bareLogo(logo)) }, FrameLayout.LayoutParams(px(30), px(30), Gravity.CENTER))
        } else iconTile(R.drawable.ic_s_film).first
        return heroRow(
            art = art,
            title = "Nuvio",
            subtitle = if (signedIn) "Continue watching from “${profile ?: "?"}”" else "Sign in to bring Continue watching here",
            badge = if (signedIn) "Connected" else "Sign in",
            badgeColor = if (signedIn) 0xFF16A34A.toInt() else RED,
        ) { open(NuvioLoginActivity::class.java) }
    }

    /** The signed-in profile's picture, with a chevron into the picker. */
    private fun pictureRow(profile: NuvioAccount.Profile): View {
        val face = ImageView(this).also { ProfilePicture.into(it, profile) }
        val row = rowShell().apply { setPadding(px(12), px(12), px(16), px(12)) }
        row.addView(face, LinearLayout.LayoutParams(px(44), px(44)))
        row.addView(textBlock("Profile picture", "The face shown for “${profile.name.ifBlank { "this profile" }}”"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(16) })
        row.addView(chevron())
        row.setOnFocusChangeListener { v, has -> focusRow(v, has) }
        row.setOnClickListener { pickPicture(profile) }
        row.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
        }
        return row
    }

    /** All sixteen portraits in a grid; OK picks one and the home screen's bar updates at once. */
    private fun pickPicture(profile: NuvioAccount.Profile) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val chosen = ProfilePicture.indexFor(this, profile)
        val grid = android.widget.GridLayout(this).apply { columnCount = 4; clipChildren = false; clipToPadding = false }
        ProfilePicture.all.forEachIndexed { i, res ->
            val face = ImageView(this).apply {
                setImageResource(res)
                scaleType = ImageView.ScaleType.CENTER_CROP
                isFocusable = true
                foreground = ProfilePicture.ring(dp)
                setOnFocusChangeListener { v, has ->
                    v.animate().scaleX(if (has) 1.12f else 1f).scaleY(if (has) 1.12f else 1f).setDuration(160).setInterpolator(RowRecyclerView.EASE).start()
                }
                setOnClickListener {
                    ProfilePicture.set(this@SettingsActivity, profile, i)
                    dialog.dismiss()
                    applyToHome(); refresh(animate = false)
                    content.post { focusRowTitled("Profile picture") }
                }
            }
            ProfilePicture.circle(face)
            // The one in use wears a small tick.
            val cell = FrameLayout(this).apply {
                clipChildren = false
                addView(face, FrameLayout.LayoutParams(px(96), px(96)))
                if (i == chosen) addView(FrameLayout(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED); setStroke(px(2), 0xFF161A22.toInt()) }
                    addView(ImageView(context).apply { setImageResource(R.drawable.ic_check) }, FrameLayout.LayoutParams(px(13), px(13), Gravity.CENTER))
                }, FrameLayout.LayoutParams(px(26), px(26), Gravity.BOTTOM or Gravity.END))
            }
            grid.addView(cell, android.widget.GridLayout.LayoutParams().apply { setMargins(px(10), px(10), px(10), px(10)) })
            if (i == chosen) face.post { face.requestFocus() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(0xF2161A22.toInt()); setStroke(px(1), 0x1FFFFFFF) }
            setPadding(px(24), px(20), px(24), px(20))
            addView(text("Choose a picture", 22f, bold = true))
            addView(text("For “${profile.name.ifBlank { "this profile" }}”", 13f, alpha = 0.55f).apply { setPadding(0, px(4), 0, px(14)) })
            addView(grid)
        }
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.6f)
        }
        dialog.show()
    }

    private fun rowsCard(): View {
        val rows = Addons.rows(this)
        val shown = rows.count { it.enabled }
        val addons = rows.map { it.addonName }.distinct().size
        val (tile, bg) = iconTile(R.drawable.ic_o_layers)
        return heroRow(
            art = tile,
            tile = bg,
            title = "Addons & rows",
            subtitle = "$addons ${if (addons == 1) "addon" else "addons"} · choose and order what appears",
            badge = "$shown on home",
            badgeColor = 0x2EFFFFFF,
        ) { open(RowsActivity::class.java) }
    }

    private fun heroRow(art: View, tile: GradientDrawable? = null, title: String, subtitle: String, badge: String, badgeColor: Int, onClick: () -> Unit): View {
        val row = rowShell(tile).apply { setPadding(px(12), px(14), px(16), px(14)) }
        row.addView(art, LinearLayout.LayoutParams(px(38), px(38)))
        row.addView(textBlock(title, subtitle), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(16) })
        row.addView(text(badge, 11f, bold = true).apply {
            setPadding(px(11), px(4), px(11), px(4))
            background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(badgeColor) }
        })
        row.addView(chevron())
        row.setOnFocusChangeListener { v, has -> focusRow(v, has) }
        row.setOnClickListener { onClick() }
        row.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
        }
        return row
    }

    // ---- Controls ----

    /** A pill switch in brand red whose knob slides when flipped. */
    private inner class PillSwitch {
        private val knob = View(this@SettingsActivity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            elevation = 2 * dp
        }
        private val track = GradientDrawable().apply { cornerRadius = 14 * dp }
        val view = FrameLayout(this@SettingsActivity).apply {
            background = track
            addView(knob, FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER_VERTICAL).apply { marginStart = px(3) })
            layoutParams = LinearLayout.LayoutParams(px(50), px(28)).apply { marginStart = px(14) }
        }

        fun set(on: Boolean, animate: Boolean) {
            track.setColor(if (on) RED else 0x33FFFFFF)
            val x = if (on) 22 * dp else 0f
            if (animate) knob.animate().translationX(x).setDuration(200).setInterpolator(OvershootInterpolator(1.4f)).start()
            else knob.translationX = x
        }
    }

    /** All choices side by side; the selected one sits in a sliding white pill. */
    private inner class Segments(option: FlixSettings.Option) {
        private val ids = option.choices.map { it.first }
        private val pill = View(this@SettingsActivity).apply {
            background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(Color.WHITE) }
        }
        private val labels = option.choices.map { (_, label) ->
            text(label, 12f, bold = true).apply { gravity = Gravity.CENTER; setPadding(px(12), 0, px(12), 0) }
        }
        private val strip = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            labels.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        }
        val view = FrameLayout(this@SettingsActivity).apply {
            background = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(0x1AFFFFFF) }
            setPadding(px(3), px(3), px(3), px(3))
            addView(pill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(32)).apply { marginStart = px(14) }
        }

        fun select(id: String, animate: Boolean) {
            val index = ids.indexOf(id).coerceAtLeast(0)
            labels.forEachIndexed { i, l ->
                l.setTextColor(if (i == index) INK else Color.WHITE)
                l.alpha = if (i == index) 1f else 0.6f
            }
            strip.post {
                val target = labels[index]
                pill.layoutParams = pill.layoutParams.apply { width = target.width }
                if (animate) pill.animate().translationX(target.left.toFloat()).setDuration(220)
                    .setInterpolator(OvershootInterpolator(1.1f)).start()
                else pill.translationX = target.left.toFloat()
            }
        }
    }

    /** For longer lists: the current choice between arrows, with dots showing where it sits in the list. */
    private inner class Stepper(option: FlixSettings.Option) {
        // As wide as the longest choice, so the row doesn't shift as the value changes.
        private val label = text("", 13f, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = option.choices.maxOf { paint.measureText(it.second) }.toInt() + px(10)
        }
        private val prev = text("‹", 18f, alpha = 0f)
        private val next = text("›", 18f, alpha = 0f)
        private val dots = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val view = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(prev)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(10); marginEnd = px(10) })
            addView(next)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(14) }
        }

        fun set(text: String, focused: Boolean, index: Int, count: Int) {
            label.text = text
            prev.alpha = if (focused) 0.8f else 0f
            next.alpha = prev.alpha
            if (dots.childCount != count) {
                dots.removeAllViews()
                repeat(count) { dots.addView(View(this@SettingsActivity), LinearLayout.LayoutParams(px(4), px(4)).apply { marginStart = px(2); marginEnd = px(2) }) }
            }
            for (i in 0 until count) dots.getChildAt(i).background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == index) RED else 0x40FFFFFF)
            }
        }

        fun nudge(delta: Int) {
            label.translationX = 8 * dp * delta
            label.animate().translationX(0f).setDuration(180).start()
        }
    }

    // ---- Helpers ----

    private fun open(target: Class<*>) {
        startActivity(Intent(this, target))
        overridePendingTransition(0, 0)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    // ---- Updates ----

    /** A card above every section while a downloaded update waits; OK installs it. */
    private fun updateBanner() {
        val update = Updater.ready(this) ?: return
        // The first bullet of the release notes, by its bold lead-in when it has one ("**Weather city:** …").
        val notes = update.notes.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("- ") || it.startsWith("* ") }
            ?.drop(2)?.let { Regex("""^\*\*(.+?):?\*\*""").find(it)?.groupValues?.get(1) ?: it.replace("**", "") }
            ?.trimEnd(':', '.')?.let { if (it.length > 90) it.take(88).trimEnd() + "…" else it }
            ?.let { "New: $it" }
        val bg = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x40E50914, 0x14E50914)).apply {
            cornerRadius = 16 * dp; setStroke(px(1), 0x55E50914)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            background = bg
            setPadding(px(16), px(14), px(16), px(14))
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(RED) }
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_o_reset) }, FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER))
            }, LinearLayout.LayoutParams(px(44), px(44)).apply { marginEnd = px(16) })
            addView(textBlock("Flix ${update.version} is ready", notes ?: "Press OK to install. Flix reopens by itself in a few seconds."),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text("Install", 14f, bold = true).apply {
                setTextColor(Color.BLACK)
                background = GradientDrawable().apply { cornerRadius = 18 * dp; setColor(Color.WHITE) }
                setPadding(px(18), px(8), px(18), px(8))
            })
            setOnFocusChangeListener { _, has -> bg.setStroke(px(if (has) 2 else 1), if (has) Color.WHITE else 0x55E50914) }
            setOnClickListener { updateNow() }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { rail.getChildAt(sectionIndex)?.requestFocus(); true } else false
            }
        }
        content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(18) })
    }

    private fun updateNow() {
        if (!Updater.canInstall(this)) {
            toast("Allow Flix Launcher to install apps, then come back")
            Updater.askPermission(this)
            return
        }
        Updater.ready(this)?.let { if (Updater.install(this)) toast("Updating to ${it.version}…"); return }
        toast("Checking for updates…")
        Thread {
            val found = runCatching { Updater.check(this, force = true) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                found.onSuccess { r ->
                    if (r == null) toast("Flix is up to date (${version()})")
                    else { toast("Updating to ${r.version}…"); Updater.install(this) }
                }.onFailure { toast("Couldn't check for updates") }
            }
        }.start()
    }

    // ---- Backup & restore ----

    private val stamp = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault())

    private fun backupSummary() = Backup.list(this).firstOrNull()?.let { "Last backup ${stamp.format(it.created)}" }
        ?: "Everything except your Nuvio sign-in"

    private fun backUp() = Thread {
        val result = runCatching { Backup.save(this) }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            result.onSuccess {
                toast("Backed up. A copy is also in Download/FlixLauncher")
                refresh(animate = false)
                // The rebuilt list would otherwise hand focus to the search box at the top.
                content.post { focusRowTitled("Back up settings") }
            }
                .onFailure { toast(it.message ?: "Couldn't back up") }
        }
    }.start()

    /** Lists backups newest first; picking one asks before replacing the current settings. */
    private fun pickBackup() {
        val backups = Backup.list(this)
        if (backups.isEmpty()) return toast("No backups yet. Copy one into Android/data/$packageName/files/backups")
        val dialog = sheet()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        backups.forEachIndexed { i, backup ->
            val row = sheetRow(R.drawable.ic_restore, stamp.format(backup.created), ago(backup.created.time) + " · " + size(backup.file.length()),
                badge = if (i == 0) "Latest" else null) { dialog.dismiss(); confirmRestore(backup) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = px(8) })
        }
        val scroll = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        // As tall as the backups need, up to about five rows; more scroll.
        dialog.setContentView(sheetPanel(R.drawable.ic_restore, "Restore settings", "Pick a backup. You'll be asked before anything changes.", scroll,
            maxListHeight = if (backups.size > 4) px(340) else -2))
        dialog.show()
        list.post { list.getChildAt(0)?.requestFocus() }
    }

    private fun confirmRestore(backup: Backup.Saved) {
        val dialog = sheet()
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            // Room for the focused button to grow without its edge being cut.
            setPadding(px(6), px(4), px(6), px(4))
            val restore = sheetButton("Restore", primary = true) {
                dialog.dismiss()
                Thread {
                    val result = runCatching { Backup.restore(this@SettingsActivity, backup) }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        result.onSuccess { applyToHome(); recreate(); toast("Settings restored") }
                            .onFailure { toast(it.message ?: "Couldn't restore that backup") }
                    }
                }.start()
            }
            addView(restore)
            addView(sheetButton("Cancel", primary = false) { dialog.dismiss() }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
            post { restore.requestFocus() }
        }
        dialog.setContentView(sheetPanel(R.drawable.ic_restore, "Restore from ${stamp.format(backup.created)}?",
            "Your current settings, favourites, rows and profile pictures are replaced by the ones in this backup. Your Nuvio sign-in stays as it is.",
            buttons))
        dialog.show()
    }

    // ---- Themed pop-ups (backup and restore, Nuvio app) ----

    private fun sheet() = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar).apply {
        window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.72f)
        }
    }

    /** The pop-up's card: an icon tile, a title and a line, then [content]. Rises in as it opens. */
    private fun sheetPanel(icon: Int, title: String, message: String, content: View, maxListHeight: Int = -2): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFA1B202A.toInt(), 0xFA12161E.toInt())).apply {
                cornerRadius = 24 * dp; setStroke(px(1), 0x1FFFFFFF)
            }
            setPadding(px(30), px(28), px(30), px(26))
            minimumWidth = px(560)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // The icon stands on its own in Flix red: no tile behind it.
                addView(ImageView(context).apply { setImageResource(icon); setColorFilter(RED) }, LinearLayout.LayoutParams(px(30), px(30)))
                addView(text(title, 22f, bold = true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(14) })
            })
            addView(text(message, 14f, alpha = 0.65f).apply { setLineSpacing(0f, 1.3f) }, LinearLayout.LayoutParams(px(500), -2).apply { topMargin = px(14) })
            addView(content, LinearLayout.LayoutParams(-1, maxListHeight).apply { topMargin = px(22) })
            alpha = 0f; translationY = 16 * dp; scaleX = 0.97f; scaleY = 0.97f
            post { animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(RowRecyclerView.EASE).start() }
        }

    /** A focusable row in a pop-up list: icon, title, a line under it, an optional red badge. */
    private fun sheetRow(icon: Int?, title: String, line: String, badge: String?, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = true
        setPadding(px(16), px(14), px(18), px(14))
        background = android.graphics.drawable.StateListDrawable().apply {
            setEnterFadeDuration(140); setExitFadeDuration(140)
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = 14 * dp; setColor(Color.WHITE) })
            addState(intArrayOf(), GradientDrawable().apply { cornerRadius = 14 * dp; setColor(0x0FFFFFFF) })
        }
        // A bare line icon, tinted like the text; null for a text-only row (never an icon in a box).
        val iconView = icon?.let { ImageView(context).apply { setImageResource(it); setColorFilter(0xB3FFFFFF.toInt()) } }
        val head = text(title, 17f, bold = true)
        val sub = text(line, 13f, alpha = 0.6f)
        iconView?.let { addView(it, LinearLayout.LayoutParams(px(22), px(22))) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(head); addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(2) })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = if (iconView != null) px(16) else px(4) })
        if (badge != null) addView(text(badge.uppercase(), 11f, bold = true).apply {
            letterSpacing = 0.1f
            background = GradientDrawable().apply { cornerRadius = 100 * dp; setColor(RED) }
            setPadding(px(10), px(4), px(10), px(4))
        })
        // Focused: white card, dark text, the way Settings' rows light up.
        setOnFocusChangeListener { _, has ->
            val ink = if (has) 0xFF0B0E14.toInt() else Color.WHITE
            head.setTextColor(ink); sub.setTextColor(ink)
            iconView?.setColorFilter(if (has) 0xFF0B0E14.toInt() else 0xB3FFFFFF.toInt())
        }
        setOnClickListener { onClick() }
    }

    private fun sheetButton(label: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 16f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(px(30), px(12), px(30), px(12))
        isFocusable = true
        val idle = Color.WHITE
        setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(0xFF0B0E14.toInt(), idle)))
        background = android.graphics.drawable.StateListDrawable().apply {
            setEnterFadeDuration(140); setExitFadeDuration(140)
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { cornerRadius = 100 * dp; setColor(Color.WHITE) })
            addState(intArrayOf(), GradientDrawable().apply {
                cornerRadius = 100 * dp
                if (primary) setColor(RED) else { setColor(0x1FFFFFFF); setStroke(px(1), 0x33FFFFFF) }
            })
        }
        setOnFocusChangeListener { v, has -> v.animate().scaleX(if (has) 1.05f else 1f).scaleY(if (has) 1.05f else 1f).setDuration(160).start() }
        setOnClickListener { onClick() }
    }

    private fun ago(time: Long): String {
        val days = ((System.currentTimeMillis() - time) / 86_400_000L).toInt()
        return when {
            days <= 0 -> "Today"
            days == 1 -> "Yesterday"
            days < 30 -> "$days days ago"
            else -> "${days / 30} months ago"
        }
    }

    private fun size(bytes: Long) = if (bytes < 1024) "$bytes bytes" else "${(bytes + 512) / 1024} KB"

    /** Asks for the weather's city; a blank answer goes back to locating the TV automatically. */
    /**
     * Picking the weather city: a search box with matching places listed under it as you
     * type (name, region and country, so the right Vellore is clear), and "Automatic" at the
     * top to go back to the internet connection's location. Sits at the top of the screen,
     * clear of the on-screen keyboard.
     */
    private fun askWeatherCity() {
        val dialog = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 22 * dp; setColor(0xF2161A22.toInt()); setStroke(px(1), 0x1FFFFFFF) }
            setPadding(px(22), px(20), px(22), px(16))
        }
        panel.addView(text("Weather city", 22f, bold = true))
        panel.addView(text("Search for your town, then pick it from the list", 13f, alpha = 0.55f).apply { setPadding(0, px(4), 0, px(14)) })
        val fieldBg = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(0x14FFFFFF); setStroke(px(2), 0x26FFFFFF) }
        val input = EditText(this).apply {
            hint = "Town or city"
            setHintTextColor(0x66FFFFFF)
            setTextColor(Color.WHITE)
            textSize = 17f
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = fieldBg
            setPadding(px(16), px(12), px(16), px(12))
            setText(FlixSettings.weatherCity(this@SettingsActivity))
            setSelection(text.length)
            setOnFocusChangeListener { _, has -> fieldBg.setStroke(px(2), if (has) Color.WHITE else 0x26FFFFFF) }
        }
        panel.addView(input)
        val status = text("", 13f, alpha = 0.55f).apply { setPadding(px(6), px(12), 0, px(4)) }
        panel.addView(status)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(list)

        fun choice(title: String, sub: String, icon: Int, chosen: Boolean, pick: () -> Unit): View {
            val (tile, tileBg) = iconTile(icon)
            return rowShell(tileBg).apply {
                addView(tile, LinearLayout.LayoutParams(px(34), px(34)).apply { marginEnd = px(14) })
                addView(textBlock(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (chosen) addView(text("✓", 16f, bold = true))
                minimumHeight = px(52)
                setOnFocusChangeListener { v, has -> focusRow(v, has) }
                setOnClickListener { pick(); dialog.dismiss() }
            }
        }
        val current = FlixSettings.weatherCity(this)
        fun done() { applyToHome(); refresh(animate = false) }
        fun show(places: List<Weather.Place>) {
            list.removeAllViews()
            list.addView(choice("Automatic", "From your internet connection", R.drawable.ic_o_tv, current.isEmpty()) {
                FlixSettings.setWeatherCity(this, ""); done()
            })
            for (p in places) list.addView(choice(p.name, p.area, R.drawable.ic_o_pin, p.name == current) {
                FlixSettings.setWeatherPlace(this, p.name, p.lat to p.lon); done()
            })
        }
        show(emptyList())

        var asked = 0
        val search = Runnable {
            val q = input.text.toString().trim()
            if (q.length < 2) { status.text = ""; show(emptyList()); return@Runnable }
            val mine = ++asked
            status.text = "Searching…"
            Thread {
                val places = Weather.search(q)
                runOnUiThread {
                    if (mine != asked || !dialog.isShowing) return@runOnUiThread
                    status.text = if (places.isEmpty()) "No place called \"$q\". Check the spelling" else "Pick your town"
                    show(places)
                }
            }.start()
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { main.removeCallbacks(search); main.postDelayed(search, 350) }
        })
        // The keyboard's search key closes it and moves to the first result.
        input.setOnEditorActionListener { v, _, _ ->
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
            list.getChildAt(if (list.childCount > 1) 1 else 0)?.requestFocus(); true
        }
        if (current.isNotEmpty()) main.post(search)

        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(px(560), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            attributes = attributes.apply { y = px(28) }
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        input.setOnClickListener {
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        dialog.setOnShowListener { input.requestFocus() }
        // The rows were rebuilt while the panel was open, so the row that opened it is gone and
        // focus would fall to the search box: put it back on the new Weather city row.
        dialog.setOnDismissListener { content.post { focusRowTitled("Weather city") } }
        dialog.show()
    }

    private fun nuvioAppSummary(): String {
        val pm = packageManager
        val pick = NuvioApps.chosen?.takeIf { NuvioApps.installed(pm, it) }
        val name = { pkg: String? -> pkg?.let { runCatching { pm.getApplicationInfo(it, 0).loadLabel(pm).toString() }.getOrNull() } }
        return if (pick != null) "Using ${name(pick)}"
        else name(NuvioApps.current(pm))?.let { "Automatic · $it" } ?: "Automatic · No Nuvio app found"
    }

    /** Which Nuvio app opens titles: Automatic, or any Nuvio or fork found on this TV. */
    /**
     * Settings › Nuvio app: a small pop-up in the same row style as the Settings list. Each app
     * shows its logo (background cut away, never in a box), name, kind, version and package id.
     */
    private fun pickNuvioApp() {
        val dialog = sheet()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 18 * dp; setColor(0xFA161A22.toInt()); setStroke(px(1), 0x1FFFFFFF) }
            setPadding(px(18), px(18), px(18), px(14))
        }
        panel.addView(text("Nuvio app", 18f, bold = true).apply { setPadding(px(12), 0, 0, 0) })
        panel.addView(text("Titles you pick on the home screen open in this app.", 12f, alpha = 0.55f)
            .apply { setPadding(px(12), px(2), 0, px(10)) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(list)
        fun done() { applyToHome(); refresh(animate = false); content.post { focusRowTitled("Nuvio app") } }
        fun row(logo: android.graphics.drawable.Drawable?, title: String, sub: String, chosen: Boolean, onClick: () -> Unit) = rowShell().apply {
            minimumHeight = px(52)
            setPadding(px(12), px(7), px(14), px(7))
            addView(ImageView(context).apply { logo?.let { setImageDrawable(it) } },
                LinearLayout.LayoutParams(px(26), px(26)).apply { marginEnd = px(14) })
            addView(textBlock(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (chosen) addView(text("In use", 12f, bold = true).apply { setTextColor(RED) })
            setOnFocusChangeListener { v, has -> focusRow(v, has) }
            setOnClickListener { onClick() }
        }
        fun fill() {
            list.removeAllViews()
            val apps = NuvioApps.scan(packageManager)
            val pick = NuvioApps.chosen?.takeIf { p -> apps.any { it.pkg == p } }
            val auto = apps.firstOrNull { it.opensTitles } ?: apps.firstOrNull()
            list.addView(row(getDrawable(R.drawable.ic_o_tv)?.mutate()?.apply { alpha = 200 }, "Automatic",
                auto?.let { "Uses ${it.label}, the best match" } ?: "No Nuvio app found yet", pick == null) {
                NuvioApps.choose(this, null); dialog.dismiss(); done()
            })
            for (a in apps) {
                val sub = listOfNotNull(a.kind.label, a.version.takeIf { it.isNotBlank() }?.let { "v$it" }, a.pkg,
                    if (a.opensTitles) null else "may not open titles").joinToString(" · ")
                list.addView(row(a.icon?.let { bareLogo(it) }, a.label, sub, a.pkg == pick) {
                    NuvioApps.choose(this, a.pkg); dialog.dismiss(); done()
                })
            }
            list.addView(row(getDrawable(R.drawable.ic_o_reset)?.mutate()?.apply { alpha = 200 }, "Rescan", "Look for Nuvio apps again", false) {
                fill(); list.getChildAt(0)?.requestFocus(); toast("Found ${NuvioApps.scan(packageManager).size} Nuvio apps")
            })
        }
        fill()
        dialog.setContentView(panel)
        dialog.window?.setLayout(px(520), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        list.post { list.getChildAt(0)?.requestFocus() }
    }

    /**
     * An app's logo without the square its icon is painted on: the colour in the icon's corner
     * (its background) fades to transparent, leaving the mark itself. Icons that are already
     * transparent at the corner come back unchanged.
     */
    private fun bareLogo(icon: android.graphics.drawable.Drawable): android.graphics.drawable.Drawable {
        val size = px(26) * 2
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size); icon.draw(android.graphics.Canvas(bmp))
        val bg = bmp.getPixel(2, 2)
        if (Color.alpha(bg) < 200) return android.graphics.drawable.BitmapDrawable(resources, bmp)
        val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size)
        for (i in px.indices) {
            val c = px[i]
            val d = Math.abs(Color.red(c) - Color.red(bg)) + Math.abs(Color.green(c) - Color.green(bg)) + Math.abs(Color.blue(c) - Color.blue(bg))
            val a = ((d - 24) * 255 / 60).coerceIn(0, 255)
            px[i] = (Math.min(a, Color.alpha(c)) shl 24) or (c and 0xFFFFFF)
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return android.graphics.drawable.BitmapDrawable(resources, bmp)
    }

    /** Focuses the row whose title is [title], if it is on screen. */
    private fun focusRowTitled(title: String) {
        fun find(v: View): View? {
            if (v is TextView && v.text?.toString() == title) {
                var p: View? = v
                while (p != null && !p.isFocusable) p = p.parent as? View
                return p
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        find(content)?.requestFocus()
    }

    /** Lists hidden apps; picking one brings it back to the All apps row. */
    private fun showHiddenApps() {
        val hidden = repo.hidden.toList()
        if (hidden.isEmpty()) return toast("No hidden apps")
        val labels = hidden.map { pkg ->
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Tap an app to show it again")
            .setItems(labels.toTypedArray()) { _, which ->
                repo.unhide(hidden[which])
                applyToHome(appsOnly = true)
            }
            .show()
    }

    /** [appsOnly]: only favourites or hidden apps changed, so home needn't rebuild its movie rows. */
    private fun applyToHome(appsOnly: Boolean = false) {
        sendBroadcast(Intent(ACTION_CHANGED).setPackage(packageName).putExtra(EXTRA_APPS_ONLY, appsOnly))
    }

    private var closing = false

    override fun finish() {
        if (closing) return super.finish()
        closing = true
        root.animate().alpha(0f).setDuration(180).setInterpolator(DecelerateInterpolator())
            .withEndAction { super.finish(); overridePendingTransition(0, 0) }.start()
    }

    /** First focusable view inside [group], searching nested cards. */
    private fun firstFocusable(group: ViewGroup): View? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.isFocusable) return child
            if (child is ViewGroup) firstFocusable(child)?.let { return it }
        }
        return null
    }

    private fun text(value: String, size: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.WHITE)
        this.alpha = alpha
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    private fun px(value: Int) = (value * dp).toInt()

    private class Section(val title: String, val blurb: String, val icon: Int)

    companion object {
        const val ACTION_CHANGED = "com.flix.launcher.SETTINGS_CHANGED"
        /** Set on [ACTION_CHANGED] when only the app tiles changed. */
        const val EXTRA_APPS_ONLY = "apps_only"
        private const val RED = 0xFFE50914.toInt()
        private const val INK = 0xFF141414.toInt()
        private val SECTIONS = listOf(
            Section("Home screen", "Where Home takes you, and how your apps look", R.drawable.ic_s_home),
            Section("Movies & shows", "What's waiting for you to watch: rows, the Top 10 and trailers", R.drawable.ic_s_film),
            Section("Clock & weather", "What the top of the screen shows", R.drawable.ic_o_clock),
            Section("Wallpaper", "The picture behind everything, and the screensaver", R.drawable.ic_o_image),
            Section("About", "Backup, Flix Launcher and this TV", R.drawable.ic_s_info),
        )
    }
}
