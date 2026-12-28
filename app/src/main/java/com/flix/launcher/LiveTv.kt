package com.flix.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Live TV from Nuvio+IPTV (com.nuvio.livetv): the channels, groups and favourites the user set
 * up there, read through its "Setup Sync" with the same Nuvio sign-in Flix already has.
 *
 * The sync carries the playlist login (Xtream Codes), favourites and hidden groups; the channel
 * list itself, logos and what's on come from the provider's own API, as Nuvio+IPTV reads them.
 * The login is only held in memory; the channel list cached on disk has no credentials in it.
 * Watching full screen hands over to Nuvio+IPTV with its own link, so its player, guide and
 * settings stay the place to manage everything.
 */
object LiveTv {
    const val PACKAGE = "com.nuvio.livetv"
    private const val SYNC_URL = "https://livetv-cloud.nuvioplusiptv.workers.dev/v1/setup"
    private const val DAY = 24 * 3600_000L

    class Channel(
        val key: String, val name: String, val number: Int,
        /** Logo addresses to try in order: iptv-org's when it knows the channel, then the provider's. */
        var logos: List<String>, val group: String, val streamId: String, val epgId: String?,
    ) {
        val logo get() = logos.firstOrNull()
    }

    class Group(val name: String, val channels: List<Channel>)

    class Lineup(val favourites: List<Channel>, val groups: List<Group>) {
        /** What the rows are built from; equal signatures need no rebuild. */
        fun signature(): List<String> = favourites.map { it.key } + groups.flatMap { g -> listOf("#" + g.name) + g.channels.map { it.key } }

        val all get() = groups.flatMap { it.channels }
    }

    class Programme(val title: String, val start: Long, val end: Long, val about: String?) {
        fun progress(now: Long = System.currentTimeMillis()) = ((now - start).toFloat() / (end - start).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    class Guide(val now: Programme?, val next: Programme?)

    /** One playlist from the synced setup: an Xtream login, or else an M3U link ([m3u]). Memory only. */
    private class Source(
        val id: String, val name: String, val server: String, val user: String, val pass: String, val ext: String,
        val m3u: String? = null, val agent: String = "",
    )

    /** How to play each M3U channel (link and request headers), by channel key. Memory only. */
    @Volatile private var links: Map<String, Pair<String, Map<String, String>>> = emptyMap()

    /** Why the last sync gave no channels, in words for the screen; null if it isn't about the playlist. */
    @Volatile var problem: String? = null
        private set

    enum class State { NOT_INSTALLED, NOT_SIGNED_IN, NO_SYNC, READY }

    @Volatile private var source: Source? = null
    @Volatile var lineup: Lineup? = null
        private set

    // ---- Background sync: the TV tab only ever reads what is already here ----

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var syncing = false
    @Volatile private var syncedAt = 0L
    /** A sync ran and still nothing could be shown: the only case the tab explains itself. */
    @Volatile var failed = false
        private set
    /** Called on the main thread whenever the lineup changed. */
    var onUpdate: (() -> Unit)? = null
    /** Called on the main thread when more logos arrived for the channels already shown. */
    var onLogos: (() -> Unit)? = null

    /**
     * Keeps the lineup ready without anyone waiting: called whenever home comes to the front.
     * The saved setup and channel list are read straight away, then a fresh sync runs quietly
     * in the background, at most every [SYNC_EVERY]. Cheap to call often.
     */
    fun warm(context: Context) {
        if (syncing || !available(context) || !NuvioAccount.isSignedIn(context)) return
        if (lineup != null && System.currentTimeMillis() - syncedAt < SYNC_EVERY) return
        syncing = true
        val app = context.applicationContext
        worker.execute {
            try {
                if (lineup == null) runCatching { load(app, offline = true) }.getOrNull()?.let { notifyUpdate() }
                val before = lineup?.signature()
                val fresh = runCatching { load(app, force = true) }.getOrNull()
                if (fresh != null) syncedAt = System.currentTimeMillis()
                failed = lineup == null
                if (fresh?.signature() != before || failed) notifyUpdate()
                // What's on now for the channels the tab opens on, so the info is there at once.
                lineup?.let { l ->
                    val byKey = l.all.associateBy { it.key }
                    (recent(app).mapNotNull { byKey[it] } + l.favourites + l.groups.take(2).flatMap { it.channels.take(3) })
                        .distinct().take(12).forEach { runCatching { guide(it) } }
                }
            } finally { syncing = false }
        }
    }

    private fun notifyUpdate() = main.post { onUpdate?.invoke() }

    private const val SYNC_EVERY = 30 * 60_000L

    fun installed(context: Context) = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)

    fun state(context: Context): State = when {
        !installed(context) -> State.NOT_INSTALLED
        !NuvioAccount.isSignedIn(context) -> State.NOT_SIGNED_IN
        lineup == null -> State.NO_SYNC
        else -> State.READY
    }

    /** Whether the TV tab should appear at all: Nuvio+IPTV is on this TV. */
    fun available(context: Context) = installed(context) && FlixSettings.isOn(context, FlixSettings.LIVE_TV)

    /**
     * Reads the synced setup and the provider's channel list (cached for a day), and builds
     * the favourites and visible groups. Blocking; call off the main thread.
     */
    /** Signed out: the channels and IPTV login belong to that account, so drop them. */
    fun forget(context: Context) {
        lineup = null; source = null; syncedAt = 0L; links = emptyMap(); problem = null
        context.cacheDir.listFiles()?.filter { it.name.startsWith("livetv") }?.forEach { it.delete() }
    }

    fun load(context: Context, force: Boolean = false, offline: Boolean = false): Lineup? {
        if (!force) lineup?.let { return it }
        val setup = (if (offline) null else NuvioAccount.liveTvSetup(context))
            ?: NuvioAccount.savedLiveTvSetup(context) ?: return null
        fun value(key: String): String? = setup.optJSONObject(key)?.opt("v")?.toString()
        val profile = NuvioAccount.profile(context)?.index
        fun perProfile(base: String): String? = value("${base}_p$profile")
            ?: setup.keys().asSequence().firstOrNull { it.startsWith("${base}_p") }?.let { value(it) }

        problem = null
        val playlists = runCatching { JSONArray(value("playlists")) }.getOrNull() ?: JSONArray()
        val enabled = (0 until playlists.length()).map { playlists.getJSONObject(it) }
            .filter { it.optBoolean("enabled", true) && it.optBoolean("importLive", true) }
        val src = enabled.firstNotNullOfOrNull { source(it) } ?: run {
            problem = when {
                enabled.isEmpty() -> "Setup Sync has no playlist yet. In Nuvio+IPTV, check that \"Playlists and logins\" is on under Setup Sync."
                enabled.any { isStalker(it) } -> "Your playlist is a Stalker portal, which Flix can't read yet. Xtream logins and M3U links work."
                else -> "Flix can't read this kind of playlist yet. Xtream logins and M3U links work."
            }
            return null
        }

        val favouriteKeys = runCatching { JSONArray(perProfile("favorites")) }.getOrNull()
            ?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val hidden = runCatching { JSONArray(perProfile("hidden_groups")) }.getOrNull()
            ?.let { a -> (0 until a.length()).map { a.getString(it) }.toHashSet() }.orEmpty()

        // The channel list keeps its own daily refresh; a fresh setup doesn't need it re-downloaded.
        val channels = runCatching { channels(context, src, offline = offline) }
            // No message text in the log: it can quote the playlist link, which holds the login.
            .onFailure { android.util.Log.w("Flix", "Live TV channels: ${it.javaClass.simpleName}") }
            .getOrNull()
        if (channels.isNullOrEmpty()) {
            if (!offline) problem = "Flix couldn't load the channels from your playlist \"${src.name}\". Check that it plays in Nuvio+IPTV."
            return null
        }
        val byKey = channels.associateBy { it.key }
        // With several playlists Nuvio+IPTV saves a hidden group as "playlist::group".
        val groups = channels.groupBy { it.group }.filterKeys { it !in hidden && "${src.id}::$it" !in hidden }
            .map { (name, list) -> Group(name, list.sortedBy { it.number }) }
        val built = Lineup(favouriteKeys.mapNotNull { byKey[it] }, groups)
        source = src
        lineup = built
        // Every logo the tab can show, fetched now and kept, so cards appear with them.
        Images.preload(built.all.flatMap { it.logos }.distinct())
        // The public logo list is large and its host can be slow: never make the channels wait for it.
        val app = context.applicationContext
        worker.execute { runCatching { addLogos(app, built) } }
        return built
    }

    private fun addLogos(context: Context, lineup: Lineup) {
        val library = fetchLogoLibrary(context) ?: return
        lineup.all.forEach { c -> libraryLogo(library, c.epgId, c.name)?.let { c.logos = (listOf(it) + c.logos).distinct() } }
        Images.preload(lineup.all.flatMap { it.logos }.distinct())
        main.post { onLogos?.invoke() }
    }

    private fun libraryLogo(library: Map<String, String>, epgId: String?, name: String): String? =
        library[epgId?.lowercase().orEmpty()] ?: library[nameKey(name)]

    private fun isStalker(p: JSONObject) = p.optString("sourceType") == "stalker" || p.has("stalkerConfig") || p.has("stalker")

    /** The playlist as something Flix can read, or null. */
    private fun source(p: JSONObject): Source? {
        if (isStalker(p)) return null
        val id = p.optString("id").takeIf { it.isNotBlank() } ?: return null
        val server = p.optString("xtreamServer").trim().trimEnd('/')
        if (server.isNotBlank()) return Source(id, p.optString("name"), server, p.optString("xtreamUsername"),
            p.optString("xtreamPassword"), if (p.optString("streamFormat") == "m3u8") "m3u8" else "ts")
        // Add-on lists and files on the other app's storage aren't links Flix can open.
        val url = p.optString("url").trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        return Source(id, p.optString("name"), "", "", "", "", m3u = url, agent = p.optString("userAgent"))
    }

    /** An M3U playlist's channels, saved encrypted for a day since its links can hold the login. */
    private fun m3uStreams(context: Context, src: Source, offline: Boolean): JSONArray? {
        val url = src.m3u ?: return null
        val cache = File(context.cacheDir, "livetv_m3u_${src.id.hashCode()}_${url.hashCode()}")
        val fresh = cache.exists() && (offline || System.currentTimeMillis() - cache.lastModified() < DAY)
        if (fresh) runCatching { JSONArray(String(SealedFile.read(context, cache))) }.getOrNull()?.let { return it }
        if (offline) return null

        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", src.agent.ifBlank { "FlixLauncher/1.0 (Android TV)" })
        val entries = try {
            val raw = java.io.BufferedInputStream(conn.inputStream)
            raw.mark(2)
            val gzip = raw.read() == 0x1f && raw.read() == 0x8b
            raw.reset()
            (if (gzip) java.util.zip.GZIPInputStream(raw) else raw).bufferedReader().use { M3u.parse(it) }
        } finally { conn.disconnect() }
        if (entries.isEmpty()) return null

        val out = JSONArray()
        entries.forEachIndexed { i, e ->
            val headers = if (src.agent.isNotBlank() && "User-Agent" !in e.headers) e.headers + ("User-Agent" to src.agent) else e.headers
            out.put(JSONObject()
                .put("id", e.url).put("u", e.url).put("h", JSONObject(headers))
                .put("n", e.name)
                .put("num", e.number ?: (i + 1))
                .put("l", e.logo?.takeIf { it.startsWith("http") } ?: "")
                .put("e", e.tvgId.orEmpty())
                .put("g", e.group))
        }
        runCatching { SealedFile.write(context, cache, out.toString().toByteArray()) }
        return out
    }

    /** The provider's live channels, keyed exactly as Nuvio+IPTV keys them, cached for a day. */
    private fun channels(context: Context, src: Source, offline: Boolean): List<Channel> {
        val cache = File(context.cacheDir, "livetv4_${src.id}.json")
        val m3u = if (src.m3u != null) m3uStreams(context, src, offline) ?: return emptyList() else null
        // Offline (the instant first paint) takes the saved list whatever its age.
        val fresh = cache.exists() && (offline || System.currentTimeMillis() - cache.lastModified() < DAY)
        val streams = m3u ?: (if (fresh) runCatching { JSONArray(cache.readText()) }.getOrNull() else null) ?: run {
            val cats = JSONArray(api(src, "get_live_categories"))
            val catNames = (0 until cats.length()).map { cats.getJSONObject(it) }
                .associate { it.optString("category_id") to it.optString("category_name") }
            val raw = JSONArray(api(src, "get_live_streams"))
            // Only what Flix needs, and nothing secret, goes to disk.
            JSONArray().also { out ->
                for (i in 0 until raw.length()) {
                    val s = raw.getJSONObject(i)
                    out.put(JSONObject()
                        .put("id", s.optString("stream_id"))
                        .put("n", s.optString("name").replace("\n", " ").trim())
                        .put("num", s.optInt("num"))
                        .put("l", s.optString("stream_icon").takeIf { it.startsWith("http") } ?: "")
                        .put("e", s.optString("epg_channel_id"))
                        .put("g", catNames[s.optString("category_id")] ?: "Uncategorized"))
                }
                SafeIo.write(cache, out.toString())
            }
        }
        val used = HashSet<String>()
        val list = (0 until streams.length()).map { streams.getJSONObject(it) }.filter { it.optString("id").isNotBlank() }
        // A provider "logo" shared by many differently named channels is a badge ("4K"), not a logo.
        val shared = list.groupBy { it.optString("l") }.filter { (url, l) -> url.isNotBlank() && l.map { it.optString("n") }.distinct().size > 3 }.keys
        val library = logoLibrary(context)
        val played = HashMap<String, Pair<String, Map<String, String>>>()
        val channels = list.map { s ->
            val name = s.optString("n")
            val epg = s.optString("e").takeIf { it.isNotBlank() && it != "null" }
            // Nuvio+IPTV's key: playlist|tvg-id|name, with #2, #3… for repeats.
            val base = "${src.id}|${epg ?: ""}|$name"
            var key = base; var n = 2
            while (!used.add(key)) key = "$base#${n++}"
            val own = s.optString("l").takeIf { it.startsWith("http") && it !in shared }
            val lib = libraryLogo(library, epg, name)
            if (s.has("u")) {
                val h = s.optJSONObject("h")
                played[key] = s.getString("u") to h?.keys()?.asSequence()?.associateWith { h.getString(it) }.orEmpty()
            }
            Channel(key, name, s.optInt("num"), listOfNotNull(lib, own).distinct(), s.optString("g"), s.optString("id"), epg)
        }
        links = played
        return channels
    }

    /**
     * Logos for channels the provider sends none for, from iptv-org's public list (the one
     * Nuvio+IPTV uses too), keyed by channel id ("sunnews.in") and by a squashed name
     * ("sunnews"). Only reads what was saved; [fetchLogoLibrary] downloads it.
     */
    private fun logoLibrary(context: Context): Map<String, String> = runCatching {
        val map = JSONObject(logoFile(context).readText())
        map.keys().asSequence().associateWith { map.getString(it) }
    }.getOrDefault(emptyMap())

    private fun logoFile(context: Context) = File(context.cacheDir, "livetv_logos.json")

    /** The list (6 MB) is fetched at most weekly and only the map is kept. Null if nothing new. */
    private fun fetchLogoLibrary(context: Context): Map<String, String>? {
        val file = logoFile(context)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 7 * DAY) return null
        val conn = URL("https://iptv-org.github.io/api/logos.json").openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 30000
        val list = JSONArray(try { SafeIo.readText(conn, 16 * 1024 * 1024) } finally { conn.disconnect() })
        val map = JSONObject()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val id = o.optString("channel").lowercase()
            val url = o.optString("url")
            if (id.isEmpty() || !url.startsWith("http") || map.has(id)) continue
            map.put(id, url)
            val short = id.substringBefore('.').filter { it.isLetterOrDigit() }
            if (short.length >= 3 && !map.has(short)) map.put(short, url)
        }
        SafeIo.write(file, map.toString())
        return logoLibrary(context)
    }

    private val NAME_PREFIX = Regex("""^\s*(?:[A-Za-z]{2,6}\s*[:|]\s*)+""")
    private val NAME_BRACKETS = Regex("""[\[(][^\])]*[\])]""")
    private val NAME_QUALITY = Regex("""(?i)\b(FHD|UHD|HD|SD|HQ|4K|HEVC|VIP|BACKUP|1080p?|720p)\b""")

    /** "TM: NEWS 7 TAMIL HD" → "news7tamil": tags, quality and symbols removed. */
    private fun nameKey(name: String): String = name
        .replace(NAME_PREFIX, "")
        .replace(NAME_BRACKETS, "")
        .replace(NAME_QUALITY, "")
        .lowercase().filter { it.isLetterOrDigit() }

    /** Where to play [channel] from, for the preview. Null until the setup is loaded. */
    fun streamUrl(channel: Channel): String? = links[channel.key]?.first ?: source?.takeIf { it.m3u == null }?.let { "${it.server}/live/${enc(it.user)}/${enc(it.pass)}/${channel.streamId}.${it.ext}" }

    /** Request headers an M3U channel asks for; empty for Xtream. */
    fun streamHeaders(channel: Channel): Map<String, String> = links[channel.key]?.second.orEmpty()

    private val guides = android.util.LruCache<String, Pair<Long, Guide>>(400)

    /** What's on now and next, from the provider's short guide; cached for ten minutes. Blocking. */
    fun guide(channel: Channel): Guide? {
        val now = System.currentTimeMillis()
        guides.get(channel.streamId)?.let { (at, g) -> if (now - at < 600_000 && (g.now?.end ?: Long.MAX_VALUE) > now) return g }
        // An M3U playlist's guide is a separate XMLTV file, which Flix doesn't read.
        val src = source?.takeIf { it.m3u == null } ?: return null
        val list = runCatching {
            JSONObject(api(src, "get_short_epg", "&stream_id=${channel.streamId}&limit=3")).optJSONArray("epg_listings")
        }.getOrNull() ?: return null
        val items = (0 until list.length()).map { list.getJSONObject(it) }.mapNotNull { e ->
            val start = e.optLong("start_timestamp") * 1000
            val end = e.optLong("stop_timestamp") * 1000
            if (start <= 0 || end <= start) return@mapNotNull null
            Programme(b64(e.optString("title")), start, end, b64(e.optString("description")).ifBlank { null })
        }.sortedBy { it.start }
        val current = items.firstOrNull { it.start <= now && now < it.end }
        val g = Guide(current, items.firstOrNull { it.start >= (current?.end ?: now) })
        guides.put(channel.streamId, now to g)
        return g
    }

    // ---- Channels hidden in Flix ----

    fun hidden(context: Context): Set<String> = prefs(context).getStringSet("livetv_hidden", emptySet()).orEmpty()

    fun hide(context: Context, channel: Channel) =
        prefs(context).edit().putStringSet("livetv_hidden", hidden(context) + channel.key).apply()

    fun unhideAll(context: Context) = prefs(context).edit().remove("livetv_hidden").apply()

    // ---- Recently watched (from Flix) ----

    private fun prefs(context: Context) = context.getSharedPreferences("flix", Context.MODE_PRIVATE)

    fun recent(context: Context): List<String> = runCatching {
        JSONArray(prefs(context).getString("livetv_recent", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
    }.getOrDefault(emptyList())

    private fun remember(context: Context, channel: Channel) {
        val list = (listOf(channel.key) + recent(context).filter { it != channel.key }).take(15)
        prefs(context).edit().putString("livetv_recent", JSONArray(list).toString()).apply()
    }

    /** Plays [channel] full screen in Nuvio+IPTV. */
    fun open(context: Context, channel: Channel?) {
        channel?.let { remember(context, it) }
        val uri = if (channel == null) "nuvio://livetv" else "nuvio://livetv/channel/" + Uri.encode(channel.key)
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { context.packageManager.getLaunchIntentForPackage(PACKAGE)?.let { context.startActivity(it) } }
    }

    fun openApp(context: Context) {
        context.packageManager.getLaunchIntentForPackage(PACKAGE)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun b64(s: String): String = runCatching { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT)).trim() }.getOrDefault(s)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun api(src: Source, action: String, extra: String = ""): String {
        val conn = URL("${src.server}/player_api.php?username=${enc(src.user)}&password=${enc(src.pass)}&action=$action$extra")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", "FlixLauncher/1.0 (Android TV)")
        // A big provider lists 15,000+ channels: well past the usual 4 MB cap.
        return try { SafeIo.readText(conn, 32 * 1024 * 1024) } finally { conn.disconnect() }
    }
}
