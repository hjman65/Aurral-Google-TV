package com.aurral.tv.core

/**
 * Compares dotted versions such as 0.2.1 and 0.10.0 number by number; a leading v is ignored.
 * A pre-release such as 0.3.0-beta.1 comes before 0.3.0, so testers are still offered the release.
 */
fun compareVersions(a: String, b: String): Int {
    fun split(v: String): Pair<List<Int>, String?> {
        val s = v.trim().removePrefix("v")
        val dash = s.indexOf('-')
        val core = if (dash < 0) s else s.substring(0, dash)
        return core.split('.').map { it.toIntOrNull() ?: 0 } to (if (dash < 0) null else s.substring(dash + 1))
    }
    fun numbers(x: List<Int>, y: List<Int>): Int {
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }
    val (x, xPre) = split(a)
    val (y, yPre) = split(b)
    numbers(x, y).let { if (it != 0) return it }
    return when {
        xPre == null && yPre == null -> 0
        xPre == null -> 1
        yPre == null -> -1
        else -> numbers(
            xPre.split('.', '-').map { p -> p.filter(Char::isDigit).toIntOrNull() ?: 0 },
            yPre.split('.', '-').map { p -> p.filter(Char::isDigit).toIntOrNull() ?: 0 },
        )
    }
}
