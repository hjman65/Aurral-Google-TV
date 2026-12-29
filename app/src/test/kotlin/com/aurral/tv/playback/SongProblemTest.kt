package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class SongProblemTest {
    private fun answered(status: Int, isPreview: Boolean = false): SongProblem {
        val cause = HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), DataSpec.Builder().setUri("http://aurral/1").build(), ByteArray(0))
        // The player may wrap what went wrong.
        return SongProblem.of(PlaybackException(null, IOException(cause), PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS), isPreview)
    }

    private fun failed(code: Int) = SongProblem.of(PlaybackException(null, null, code), isPreview = false)

    @Test fun `the server's answer says what was wrong`() {
        assertEquals(SongProblem.MISSING, answered(404))
        assertEquals(SongProblem.NO_PREVIEW, answered(404, isPreview = true))
        assertEquals(SongProblem.REFUSED, answered(401))
        assertEquals(SongProblem.REFUSED, answered(403))
        assertEquals(SongProblem.SERVER_ERROR, answered(500))
        assertEquals(SongProblem.CONNECTION, answered(503))
        assertEquals(SongProblem.OTHER, answered(429))
    }

    @Test fun `without an answer it was the connection, the file or something else`() {
        assertEquals(SongProblem.CONNECTION, failed(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(SongProblem.UNPLAYABLE, failed(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertEquals(SongProblem.UNPLAYABLE, failed(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(SongProblem.OTHER, failed(PlaybackException.ERROR_CODE_UNSPECIFIED))
    }

    @Test fun `why the music stopped is only said when the songs agree`() {
        val same = SongProblem.whyStopped(List(3) { SongProblem.MISSING })
        assertTrue(same, "couldn't find the last 3 songs" in same)
        val mixed = SongProblem.whyStopped(listOf(SongProblem.MISSING, SongProblem.SERVER_ERROR, SongProblem.MISSING))
        assertEquals("Music stopped: the last 3 songs wouldn't play. See Settings → Recent problems.", mixed)
    }
}
