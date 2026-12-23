package com.aurral.tv.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One play the server hasn't been told about yet, and whose it is. Holds no token. */
@Serializable
data class HeldPlay(
    val track: Track,
    val playedAt: Long,
    val serverUrl: String,
    val userId: Long? = null,
)

/**
 * Plays waiting to reach the server. They are kept on the TV until it takes
 * them, so closing the app while the server is down loses none. Not
 * thread-safe: use it from one thread.
 */
class PlayOutbox(
    stored: String?,
    private val save: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val held = ArrayDeque<HeldPlay>()
    private var sending = false

    init {
        stored?.let { runCatching { AurralJson.decodeFromString(serializer, it) }.getOrNull() }?.let(held::addAll)
        trim()
    }

    val size: Int get() = held.size

    fun add(play: HeldPlay) {
        held.addLast(play)
        trim()
        store()
    }

    /**
     * Sends what is held, oldest first, each as the user who played it. [send]
     * gives false when that user isn't signed in here now, and their plays
     * wait. A play the server refuses for good is dropped; any other failure
     * leaves that user's plays, in order, for the next try.
     */
    suspend fun flush(send: suspend (HeldPlay) -> Boolean) {
        if (sending) return
        sending = true
        try {
            val stuck = HashSet<Pair<String, Long?>>()
            while (true) {
                val play = held.firstOrNull { (it.serverUrl to it.userId) !in stuck } ?: break
                val done = try {
                    send(play)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e is ApiException && e.status in REFUSED
                }
                if (done) {
                    held.remove(play)
                    store()
                } else {
                    stuck += play.serverUrl to play.userId
                }
            }
        } finally {
            sending = false
        }
    }

    private fun trim() {
        held.removeAll { now() - it.playedAt > KEEP_MS }
        while (held.size > MOST) held.removeFirst()
    }

    private fun store() = save(AurralJson.encodeToString(serializer, held.toList()))

    private companion object {
        val serializer = ListSerializer(HeldPlay.serializer())
        const val MOST = 500
        const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        /** Answers that would be the same every time. */
        val REFUSED = setOf(400, 404, 409, 413, 422)
    }
}
