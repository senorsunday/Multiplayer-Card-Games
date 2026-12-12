package com.cardgames.core.platform

/**
 * Small `String.format` subset for non-JVM targets: `%s`, `%d`, positional `%n$s` / `%n$d`, and `%%`.
 * Any other specifier is copied through unchanged so a malformed pattern still renders readably.
 */
object MiniFormat {
    fun format(pattern: String, args: Array<out Any?>): String {
        val sb = StringBuilder(pattern.length + 16)
        var i = 0
        var next = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c != '%' || i + 1 >= pattern.length) {
                sb.append(c); i++; continue
            }
            var j = i + 1
            if (pattern[j] == '%') {
                sb.append('%'); i = j + 1; continue
            }
            if (pattern[j] == 'n') {
                sb.append('\n'); i = j + 1; continue
            }
            var index = -1
            val digitsStart = j
            while (j < pattern.length && pattern[j].isDigit()) j++
            if (j < pattern.length && pattern[j] == '$' && j > digitsStart) {
                // An index too big for an Int is malformed: copy the specifier through like any other.
                index = pattern.substring(digitsStart, j).toIntOrNull()?.minus(1) ?: -2
                j++
            } else {
                j = digitsStart
            }
            if (index != -2 && j < pattern.length && (pattern[j] == 's' || pattern[j] == 'd')) {
                val argIndex = if (index >= 0) index else next++
                if (argIndex >= args.size) throw IllegalArgumentException("Missing format argument ${argIndex + 1}")
                val arg = args[argIndex]
                if (pattern[j] == 'd' && arg !is Number) throw IllegalArgumentException("%d needs a number")
                sb.append(arg.toString())
                i = j + 1
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }
}
