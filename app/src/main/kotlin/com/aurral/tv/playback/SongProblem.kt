package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/**
 * Why a song wouldn't play, in words that say where to look.
 * [song] is about one song, and [stopped] about [FailedSongs.MOST] in a row.
 */
enum class SongProblem(val song: String, val stopped: String) {
    MISSING(
        "Your server couldn't find that song.",
        "your server couldn't find the last ${FailedSongs.MOST} songs. Their files may have been moved or deleted.",
    ),
    NO_PREVIEW(
        "No preview of that song was found.",
        "no previews were found for the last ${FailedSongs.MOST} songs.",
    ),
    REFUSED(
        "Your server refused to send that song.",
        "your server refused the last ${FailedSongs.MOST} songs. Try signing in again.",
    ),
    SERVER_ERROR(
        "Your server had an error sending that song.",
        "your server had an error sending the last ${FailedSongs.MOST} songs. Check Aurral's logs.",
    ),
    CONNECTION(
        "Lost the connection to the server.",
        "the connection to your server kept dropping.",
    ),
    UNPLAYABLE(
        "This TV couldn't play that song's file.",
        "this TV couldn't play the files of the last ${FailedSongs.MOST} songs.",
    ),
    OTHER(
        "Couldn't play that song.",
        "the last ${FailedSongs.MOST} songs wouldn't play.",
    );

    companion object {
        @OptIn(UnstableApi::class)
        fun of(error: PlaybackException, isPreview: Boolean): SongProblem {
            val status = generateSequence<Throwable>(error) { it.cause }.take(8)
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            return when {
                status == 404 || status == 410 -> if (isPreview) NO_PREVIEW else MISSING
                status == 401 || status == 403 -> REFUSED
                status in 502..504 -> CONNECTION
                status != null && status >= 500 -> SERVER_ERROR
                status != null -> OTHER
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> CONNECTION
                // Media3 numbers what is wrong with a file from 3000, and with decoding it from 4000.
                error.errorCode in 3000..4999 -> UNPLAYABLE
                else -> OTHER
            }
        }

        /** Why the music stopped, after songs that failed as [problems] say. */
        fun whyStopped(problems: List<SongProblem>): String =
            "Music stopped: " + (problems.distinct().singleOrNull()?.stopped ?: "${OTHER.stopped} See Settings → Recent problems.")
    }
}
