package com.aurral.tv.core

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * JavaScript's encodeURIComponent: everything but `A–Z a–z 0–9 - _ . ! ~ * ' ( )`
 * is percent-encoded as UTF-8. Aurral builds favorite ids with it, so the
 * client must match it byte for byte.
 */
fun encodeURIComponent(value: String): String {
    val unreserved = "-_.!~*'()"
    val out = StringBuilder()
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val c = byte.toInt() and 0xff
        val ch = c.toChar()
        if (c < 0x80 && (ch.isLetterOrDigit() || unreserved.indexOf(ch) >= 0)) {
            out.append(ch)
        } else {
            out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xf])
        }
    }
    return out.toString()
}

/**
 * The id the favorites API addresses an entity by. Mirrors subsonicId on the
 * server, which leaves the colons in keys readable.
 */
fun favoriteEntityId(kind: String, identityKey: String): String =
    "$kind:${encodeURIComponent(identityKey).replace("%3A", ":")}"

internal fun urlSegment(value: String): String = encodeURIComponent(value)

/** Undoes [urlSegment]. A segment that was never encoded properly stays as it is. */
internal fun decodeSegment(value: String): String =
    runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)

// The Charset overload is Java 10 and Android 13; the name form works everywhere.
internal fun urlQuery(value: String): String = URLEncoder.encode(value, "UTF-8")
