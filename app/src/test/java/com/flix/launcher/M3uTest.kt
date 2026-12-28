package com.flix.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uTest {
    private fun parse(text: String) = M3u.parse(text.trimIndent().reader().buffered())

    @Test fun readsNamesGroupsLogosAndNumbers() {
        val c = parse("""
            #EXTM3U url-tvg="http://x/guide.xml"
            #EXTINF:-1 tvg-id="sun.in" tvg-logo="http://x/s.png" group-title="Tamil;HD" tvg-chno="7",Sun TV, HD
            http://host/live/u/p/1.ts
        """).single()
        assertEquals("Sun TV, HD", c.name)
        assertEquals("sun.in", c.tvgId)
        assertEquals("Tamil", c.group)
        assertEquals("http://x/s.png", c.logo)
        assertEquals(7, c.number)
    }

    @Test fun readsHeadersWithoutLeakingThemToTheNextChannel() {
        val list = parse("""
            #EXTINF:-1,One
            #EXTVLCOPT:http-user-agent="Agent/1"
            http://host/1.m3u8|Referer=http%3A%2F%2Fsite
            #EXTINF:-1,Two
            #EXTGRP:News
            http://host/2.m3u8
        """)
        assertEquals(mapOf("User-Agent" to "Agent/1", "Referer" to "http://site"), list[0].headers)
        assertEquals("http://host/1.m3u8", list[0].url)
        assertEquals(emptyMap<String, String>(), list[1].headers)
        assertEquals("News", list[1].group)
        assertEquals("Uncategorized", list[0].group)
    }

    @Test fun skipsFilmsAndEpisodes() {
        val list = parse("""
            #EXTINF:-1,Film
            http://host/movie/u/p/9.mkv
            #EXTINF:-1,Episode
            http://host/series/u/p/10.ts
            #EXTINF:-1,Live
            http://host/u/p/11
        """)
        assertEquals(listOf("Live"), list.map { it.name })
    }
}
