package com.aurral.tv.core

/**
 * Turns what someone typed with a remote into server origins to try, best
 * guess first. "192.168.1.20:3001" becomes http://192.168.1.20:3001, and
 * "music.example.com" tries https before http. A trailing `/api` and slashes
 * are dropped; any other path stays, for a server behind a reverse proxy
 * under a sub-path.
 */
object ServerAddress {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun candidates(input: String): List<String> {
        val trimmed = input.trim().replace(" ", "")
        if (trimmed.isEmpty()) return emptyList()
        if (scheme.containsMatchIn(trimmed)) {
            val lower = trimmed.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return emptyList()
            return listOf(clean(trimmed))
        }
        val cleaned = clean(trimmed)
        val authority = cleaned.substringBefore('/')
        val host = hostOf(authority)
        val local = isLocal(host) || authority.length > host.length + 2 && authority.endsWith(":3001")
        return if (local) {
            listOf("http://$cleaned", "https://$cleaned")
        } else {
            listOf("https://$cleaned", "http://$cleaned")
        }
    }

    private fun clean(value: String): String {
        var out = value.trimEnd('/')
        if (out.endsWith("/api", ignoreCase = true)) out = out.dropLast(4).trimEnd('/')
        return out
    }

    private fun hostOf(authority: String): String {
        val withoutUser = authority.substringAfterLast('@')
        if (withoutUser.startsWith("[")) return withoutUser.substringBefore(']') + "]"
        return withoutUser.substringBefore(':').lowercase()
    }

    /** Hosts a home network serves, where Aurral usually runs on plain http. */
    fun isLocal(host: String): Boolean {
        if (host == "localhost" || host.startsWith("[")) return true
        if (ipv4.matches(host)) {
            val parts = host.split('.').map { it.toInt() }
            return parts[0] == 10 || parts[0] == 127 ||
                (parts[0] == 192 && parts[1] == 168) ||
                (parts[0] == 172 && parts[1] in 16..31) ||
                (parts[0] == 169 && parts[1] == 254) ||
                (parts[0] == 100 && parts[1] in 64..127) // Tailscale's CGNAT range
        }
        return !host.contains('.') ||
            listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net").any { host.endsWith(it) }
    }
}
