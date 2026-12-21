package nl.redjeplant.core.sql

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Splits an SQL script into statements, because a prepared statement runs only the first one.
 * Handles '…' strings, "…" and `…` identifiers, -- and /* */ comments. CREATE TRIGGER bodies are not
 * supported (their inner semicolons would split); the shared migrations have none, and this fails loudly
 * if one appears.
 */
object SqlScript {
    fun split(script: String): List<String> {
        val statements = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < script.length) {
            val c = script[i]
            when {
                c == '\'' || c == '"' || c == '`' -> {
                    val end = closing(script, i, c)
                    current.append(script, i, end)
                    i = end
                }
                c == '-' && script.startsWith("--", i) -> {
                    i = script.indexOf('\n', i).let { if (it < 0) script.length else it }
                }
                c == '/' && script.startsWith("/*", i) -> {
                    val end = script.indexOf("*/", i + 2)
                    require(end >= 0) { "unterminated comment" }
                    i = end + 2
                }
                c == ';' -> {
                    current.toString().trim().takeIf { it.isNotEmpty() }?.let(statements::add)
                    current.clear()
                    i++
                }
                else -> {
                    current.append(c)
                    i++
                }
            }
        }
        current.toString().trim().takeIf { it.isNotEmpty() }?.let(statements::add)
        for (s in statements) {
            require(!Regex("^CREATE\\s+(TEMP\\w*\\s+)?TRIGGER", RegexOption.IGNORE_CASE).containsMatchIn(s)) {
                "triggers are not supported by SqlScript"
            }
        }
        return statements
    }

    fun execute(connection: SQLiteConnection, script: String) {
        for (statement in split(script)) connection.execSQL(statement)
    }

    /** Index just past the closing quote; a doubled quote is an escaped quote. */
    private fun closing(s: String, start: Int, quote: Char): Int {
        var i = start + 1
        while (i < s.length) {
            if (s[i] == quote) {
                if (i + 1 < s.length && s[i + 1] == quote) i += 2 else return i + 1
            } else {
                i++
            }
        }
        throw IllegalArgumentException("unterminated quote")
    }
}
