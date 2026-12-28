package com.flix.launcher

import java.io.BufferedReader

/**
 * The live channels in an M3U playlist, read the way Nuvio+IPTV reads them, so names, groups
 * and channel keys match what the user sees there. Films and episodes (an "m3u_plus" link can
 * list 100,000 of them) are skipped.
 */
object M3u {
    class Entry(
        val name: String, val tvgId: String?, val logo: String?, val group: String,
        val number: Int?, val url: String, val headers: Map<String, String>,
    )

    private val ATTRIBUTE = Regex("""([A-Za-z0-9_-]+)\s*=\s*(?:"([^"]*)"|([^\s",]+))""")
    private val VIDEO_FILE = Regex("""(?i)(/(movie|series)/|\.(mp4|mkv|avi|mov)$)""")

    fun parse(reader: BufferedReader, limit: Int = 30_000): List<Entry> {
        val out = ArrayList<Entry>()
        var info: String? = null
        var extGroup: String? = null
        val headers = LinkedHashMap<String, String>()
        for (raw in reader.lineSequence()) {
            val line = raw.trim().removePrefix("\uFEFF")
            when {
                line.isEmpty() -> {}
                line.startsWith("#EXTINF", true) -> { info = line; extGroup = null }
                line.startsWith("#EXTGRP:", true) -> extGroup = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:", true) -> {
                    val option = line.substringAfter(':')
                    val value = option.substringAfter('=', "").trim().removeSurrounding("\"")
                    header(option.substringBefore('=').trim().removePrefix("http-"))?.let { headers[it] = value }
                }
                line.startsWith("#") -> {}
                else -> {
                    val link = line.substringBefore('|').trim()
                    val i = info
                    if (i != null && link.contains("://") && !VIDEO_FILE.containsMatchIn(link.substringBefore('?'))) {
                        val a = ATTRIBUTE.findAll(i).associate { it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groupValues[3]) }
                        // "url|User-Agent=…&Referer=…", as Kodi writes it.
                        line.substringAfter('|', "").split('&').forEach { part ->
                            header(part.substringBefore('=').trim())?.let { headers[it] = decode(part.substringAfter('=', "")) }
                        }
                        (a["user-agent"] ?: a["http-user-agent"])?.let { headers["User-Agent"] = it }
                        a["http-referrer"]?.let { headers["Referer"] = it }
                        val group = a["group-title"]?.trim()?.takeIf { it.isNotEmpty() } ?: extGroup
                        out.add(Entry(
                            name = title(i).ifBlank { a["tvg-name"].orEmpty() }.ifBlank { "Channel" }.trim(),
                            tvgId = a["tvg-id"]?.trim()?.takeIf { it.isNotEmpty() },
                            logo = (a["tvg-logo"] ?: a["logo"])?.trim()?.takeIf { it.isNotEmpty() },
                            group = group?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() } ?: "Uncategorized",
                            number = (a["tvg-chno"] ?: a["channel-number"] ?: a["tvg-num"])?.trim()?.toIntOrNull(),
                            url = link, headers = if (headers.isEmpty()) emptyMap() else headers.toMap(),
                        ))
                        if (out.size >= limit) break
                    }
                    info = null; extGroup = null; headers.clear()
                }
            }
        }
        return out
    }

    /** The display name follows the first comma outside quotes. */
    private fun title(info: String): String {
        var quoted = false
        info.forEachIndexed { i, c ->
            if (c == '"') quoted = !quoted
            else if (c == ',' && !quoted) return info.substring(i + 1).trim()
        }
        return ""
    }

    private fun header(name: String) = when (name.lowercase()) {
        "user-agent" -> "User-Agent"
        "referer", "referrer" -> "Referer"
        "origin" -> "Origin"
        "cookie" -> "Cookie"
        else -> null
    }

    private fun decode(s: String) = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}
