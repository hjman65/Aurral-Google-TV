package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivitySourceTest {
    private fun item(json: String): ActivityItem = AurralJson.decodeFromString(ActivityItem.serializer(), json)

    @Test fun `a song names its downloader as the web app does`() {
        assertEquals("yt-dlp", item("""{"id":"1","downloadSource":"ytdlp","source":"aurral"}""").sourceLabel)
        assertEquals("slskd", item("""{"id":"1","downloadClient":"slskd"}""").sourceLabel)
    }

    @Test fun `an album's summary comes first`() {
        assertEquals("slskd, Usenet", item("""{"id":"1","sourceSummary":"slskd, Usenet","actualDownloadSource":"slskd"}""").sourceLabel)
        assertEquals("Tidarr", item("""{"id":"1","actualDownloadSource":"tidarr"}""").sourceLabel)
    }

    @Test fun `who asked is not where it came from`() {
        assertNull(item("""{"id":"1","source":"aurral"}""").sourceLabel)
        assertNull(item("""{"id":"1","downloadSource":"unknown"}""").sourceLabel)
        assertEquals("Lidarr", item("""{"id":"1","source":"lidarr"}""").sourceLabel)
        assertEquals("NewThing", item("""{"id":"1","downloadSource":"NewThing"}""").sourceLabel)
    }
}
