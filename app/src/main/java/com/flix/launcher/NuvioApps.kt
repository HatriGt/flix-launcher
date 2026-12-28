package com.flix.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri

/**
 * Every Nuvio-like app on the TV, and which one the user wants Flix to use.
 *
 * Nuvio has many forks now, so Flix doesn't guess a single package. It scores each
 * launchable app: a known Nuvio package, Nuvio's own main screen inside, an app that opens
 * nuvio:// links, or just a name that sounds like Nuvio. The user picks one at setup or in
 * Settings; "Automatic" (no choice saved) takes the best match.
 */
object NuvioApps {
    enum class Kind(val label: String) { OFFICIAL("Official"), FORK("Fork"), NAME_ONLY("Name match only") }

    class App(val pkg: String, val label: String, val version: String, val kind: Kind, val icon: Drawable?) {
        /** Forks that can't open nuvio:// links still launch, but titles from Flix won't open in them. */
        val opensTitles get() = kind != Kind.NAME_ONLY
    }

    val KNOWN = listOf("com.nuvio.tv", "com.nuvio.app", "com.nuvio.livetv")
    const val NUVIO_ACTIVITY = "com.nuvio.tv.MainActivity"

    private const val KEY_CHOICE = "nuvio_app"
    private const val KEY_SEEN = "nuvio_seen"
    private const val KEY_NOTICE = "nuvio_notice"
    private fun prefs(c: Context) = c.getSharedPreferences("flix", Context.MODE_PRIVATE)

    /** The saved choice, read once per process so [MainActivity.findNuvio] needs no Context. */
    @Volatile var chosen: String? = null; private set

    fun load(c: Context) { chosen = prefs(c).getString(KEY_CHOICE, null)?.takeIf { it.isNotBlank() } }

    /** Saves [pkg] as the Nuvio to use, or null for Automatic. */
    fun choose(c: Context, pkg: String?) {
        prefs(c).edit().putString(KEY_CHOICE, pkg.orEmpty()).apply()
        chosen = pkg
        rememberSeen(c, scan(c.packageManager).map { it.pkg })
    }

    fun installed(pm: PackageManager, pkg: String) = runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess

    /** Best match first: official, then forks that open titles, then name-only matches. */
    fun scan(pm: PackageManager): List<App> {
        val launchable = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { cat ->
            runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0) }.getOrDefault(emptyList())
        }.map { it.activityInfo.packageName }.distinct()
        val linkApps = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("nuvio://detail/movie/tt0111161")), 0)
        }.getOrDefault(emptyList()).map { it.activityInfo.packageName }.toSet()
        val stremioApps = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///detail/movie/tt0111161")), 0)
        }.getOrDefault(emptyList()).map { it.activityInfo.packageName }.toSet()

        return launchable.mapNotNull { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString()
            val kind = when {
                pkg in KNOWN -> Kind.OFFICIAL
                pkg in linkApps || hasNuvioScreen(pm, pkg) -> Kind.FORK
                // Stremio itself takes these links too, so the name still has to say Nuvio.
                soundsLikeNuvio(label) || soundsLikeNuvio(pkg) -> if (pkg in stremioApps) Kind.FORK else Kind.NAME_ONLY
                else -> return@mapNotNull null
            }
            val version = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull().orEmpty()
            App(pkg, label, version, kind, runCatching { pm.getApplicationIcon(pkg) }.getOrNull())
        }.sortedWith(compareBy<App> { it.kind.ordinal }.thenBy { KNOWN.indexOf(it.pkg).let { i -> if (i < 0) 99 else i } }.thenBy { it.label.lowercase() })
    }

    private fun hasNuvioScreen(pm: PackageManager, pkg: String) =
        runCatching { pm.getActivityInfo(ComponentName(pkg, NUVIO_ACTIVITY), 0) }.isSuccess

    /** "Nuvio Plus", "NuvioTV Mod", "nuvi0", "com.foo.nuvio": letters only, then look for nuvio. */
    internal fun soundsLikeNuvio(s: String): Boolean {
        val t = s.lowercase().replace('0', 'o').filter { it.isLetter() }
        return "nuvio" in t
    }

    /** The app Flix should use right now: the saved choice while it is installed, else the best match. */
    fun current(pm: PackageManager): String? {
        chosen?.takeIf { installed(pm, it) }?.let { return it }
        val apps = scan(pm)
        return (apps.firstOrNull { it.opensTitles } ?: apps.firstOrNull())?.pkg
    }

    // ---- Home screen notices ----

    /**
     * Checks for a vanished choice or a newly installed fork. Returns the message to show
     * on the home screen, at most once each, with an optional fork to switch to.
     */
    fun notice(c: Context): Pair<String, App?>? {
        val pm = c.packageManager
        val p = prefs(c)
        val apps = scan(pm)
        val pick = chosen
        if (pick != null && !installed(pm, pick)) {
            choose(c, null)
            val name = p.getString("${KEY_CHOICE}_label", null) ?: "Your Nuvio app"
            return "$name was uninstalled. Flix switched back to Automatic" to null
        }
        val seen = p.getStringSet(KEY_SEEN, null)
        rememberSeen(c, apps.map { it.pkg })
        if (seen == null || pick != null) return null // first run, or the user already chose
        val fresh = apps.firstOrNull { it.pkg !in seen && it.opensTitles } ?: return null
        if (apps.size < 2) return null
        return "Found ${fresh.label}. To use it for titles, pick it in Settings › Nuvio variant or fork" to fresh
    }

    private fun rememberSeen(c: Context, pkgs: List<String>) {
        val p = prefs(c).edit().putStringSet(KEY_SEEN, pkgs.toSet())
        chosen?.let { pkg -> runCatching { c.packageManager.getApplicationInfo(pkg, 0).loadLabel(c.packageManager).toString() }.getOrNull()?.let { p.putString("${KEY_CHOICE}_label", it) } }
        p.apply()
    }

    /** Setup shows its picker once; afterwards the choice lives in Settings. */
    fun setupPicked(c: Context) = prefs(c).getBoolean("${KEY_NOTICE}_setup", false)
    fun markSetupPicked(c: Context) = prefs(c).edit().putBoolean("${KEY_NOTICE}_setup", true).apply()
}
