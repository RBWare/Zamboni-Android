package io.rbware.zamboni.data.scores

/*
 * Helpers for reading data out of web pages, for leagues without a plain JSON API.
 */

/**
 * The JSON object or array starting at [start] in this text (the rest of which may be anything),
 * or null if there is none or it isn't closed.
 */
internal fun String.jsonAt(start: Int): String? {
    if (start !in indices || (this[start] != '{' && this[start] != '[')) return null
    var depth = 0
    var inString = false
    var i = start
    while (i < length) {
        val c = this[i]
        when {
            inString && c == '\\' -> i++ // Skip the escaped character.
            c == '"' -> inString = !inString
            inString -> Unit
            c == '{' || c == '[' -> depth++
            c == '}' || c == ']' -> if (--depth == 0) return substring(start, i + 1)
        }
        i++
    }
    return null
}

private val HTML_ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);")

/** Replaces the character references that turn up in attribute values and names. */
internal fun String.unescapeHtml(): String {
    if ('&' !in this) return this
    return HTML_ENTITY.replace(this) { match ->
        val name = match.groupValues[1]
        when {
            name.startsWith("#x", ignoreCase = true) -> codePoint(name.drop(2).toIntOrNull(16))
            name.startsWith("#") -> codePoint(name.drop(1).toIntOrNull())
            else -> when (name) {
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                "lt" -> "<"
                "gt" -> ">"
                "nbsp" -> " "
                else -> null
            }
        } ?: match.value
    }
}

private fun codePoint(value: Int?): String? =
    value?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
