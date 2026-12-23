package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRequestTest {
    @Test fun `only a request to play is one`() {
        assertNull(VoiceRequest.parse("radiohead"))
        assertNull(VoiceRequest.parse("Playground Love"))
        assertEquals("radiohead", VoiceRequest.parse("play radiohead")?.name)
    }

    @Test fun `reads the kind, the artist and shuffle`() {
        assertEquals(VoiceRequest("Kid A", "Radiohead", VoiceKind.ALBUM, spoken = "Kid A by Radiohead"), VoiceRequest.parse("Play the album Kid A by Radiohead on Aurral TV."))
        assertEquals(VoiceKind.ARTIST, VoiceRequest.parse("play songs by Queen")?.kind)
        assertEquals("Queen", VoiceRequest.parse("play some music by Queen")?.name)
        assertEquals("road trip", VoiceRequest.parse("play my road trip playlist")?.name)
        assertEquals(VoiceKind.PLAYLIST, VoiceRequest.parse("play my road trip playlist")?.kind)
        assertTrue(VoiceRequest.parse("shuffle Queen")!!.shuffle)
        assertTrue(VoiceRequest.parse("play some music")!!.isAnything)
        assertTrue(VoiceRequest.parse("play")!!.isAnything)
    }

    private fun song(id: String, title: String, artist: String) = LibrarySearchTrack(id, title, artist, streamPath = "/library/stream/1/$id")

    private val library = LibrarySearch(
        artists = listOf(LibrarySearchArtist("a0", name = "Queensrÿche"), LibrarySearchArtist("a1", name = "Queen"), LibrarySearchArtist("a2", name = "The Beatles")),
        albums = listOf(LibrarySearchAlbum("b1", title = "Queen", artistName = "Queen"), LibrarySearchAlbum("b2", title = "Thriller 25", artistName = "Michael Jackson")),
        tracks = listOf(
            song("1", "Hurt", "Nine Inch Nails"),
            song("2", "Hurt", "Johnny Cash"),
            song("3", "Déjà Vu", "Beyoncé"),
            LibrarySearchTrack("4", "Missing", "Nobody"),
        ),
        playlists = listOf(LibrarySearchPlaylist("p1", "Road Trip!")),
    )

    private fun pick(said: String) = pickMatch(VoiceRequest.parse(said)!!, library)

    @Test fun `picks the closest name, artists first`() {
        assertEquals("a1", (pick("play queen") as VoiceMatch.Artist).artist.id)
        assertEquals("a2", (pick("play beatles") as VoiceMatch.Artist).artist.id)
        assertEquals("b1", (pick("play the album queen") as VoiceMatch.Album).album.id)
        assertEquals("b2", (pick("play thriller") as VoiceMatch.Album).album.id)
        assertEquals("p1", (pick("play road trip") as VoiceMatch.Playlist).playlist.id)
    }

    @Test fun `by names the artist, and accents don't matter`() {
        assertEquals("2", (pick("play hurt by johnny cash") as VoiceMatch.Song).track.id)
        assertEquals("3", (pick("play deja vu by beyonce") as VoiceMatch.Song).track.id)
        assertNull(pick("play hurt by adele"))
    }

    @Test fun `a song without a file isn't picked`() {
        assertNull(pick("play the song missing"))
    }
}
