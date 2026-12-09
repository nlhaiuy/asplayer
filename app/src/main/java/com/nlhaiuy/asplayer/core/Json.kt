package com.nlhaiuy.asplayer.core

/** 极小的 JSON 读写：对象为 Map，数组为 List，数字为 Long 或 Double。格式错误抛 IllegalArgumentException。 */
object Json {
    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value(0)
        reader.space()
        require(reader.end()) { "trailing data" }
        return value
    }

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> quote(out, value)
            is Boolean, is Int, is Long -> out.append(value.toString())
            is Number -> out.append(value.toDouble().takeIf { it.isFinite() }?.toString() ?: "null")
            is Map<*, *> -> {
                out.append('{')
                value.entries.forEachIndexed { i, entry ->
                    if (i > 0) out.append(',')
                    quote(out, entry.key.toString())
                    out.append(':')
                    append(out, entry.value)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                value.forEachIndexed { i, item ->
                    if (i > 0) out.append(',')
                    append(out, item)
                }
                out.append(']')
            }
            else -> quote(out, value.toString())
        }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    private class Reader(private val s: String) {
        private var i = 0

        fun end() = i >= s.length

        fun space() {
            while (i < s.length && (s[i].isWhitespace() || s[i] == '﻿')) i++
        }

        private fun peek(): Char {
            require(i < s.length) { "unexpected end" }
            return s[i]
        }

        private fun expect(c: Char) {
            require(peek() == c) { "expected $c at $i" }
            i++
        }

        fun value(depth: Int): Any? {
            require(depth < 64) { "too deep" }
            space()
            return when (peek()) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            require(s.startsWith(word, i)) { "bad literal at $i" }
            i += word.length
            return value
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            expect('{')
            space()
            if (peek() == '}') {
                i++
                return result
            }
            while (true) {
                space()
                val key = string()
                space()
                expect(':')
                result[key] = value(depth + 1)
                space()
                if (peek() == ',') i++ else break
            }
            expect('}')
            return result
        }

        private fun array(depth: Int): List<Any?> {
            val result = ArrayList<Any?>()
            expect('[')
            space()
            if (peek() == ']') {
                i++
                return result
            }
            while (true) {
                result.add(value(depth + 1))
                space()
                if (peek() == ',') i++ else break
            }
            expect(']')
            return result
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                val c = peek()
                i++
                if (c == '"') return out.toString()
                if (c != '\\') {
                    out.append(c)
                    continue
                }
                val e = peek()
                i++
                when (e) {
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'u' -> {
                        require(i + 4 <= s.length) { "bad escape" }
                        out.append(s.substring(i, i + 4).toInt(16).toChar())
                        i += 4
                    }
                    else -> out.append(e)
                }
            }
        }

        private fun number(): Any {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val raw = s.substring(start, i)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw IllegalArgumentException("bad value at $start")
        }
    }
}

fun Any?.obj(): Map<*, *>? = this as? Map<*, *>
fun Any?.list(): List<*> = this as? List<*> ?: emptyList<Any?>()
fun Map<*, *>.str(key: String): String? = (this[key] as? String)?.takeIf { it.isNotBlank() }
fun Map<*, *>.long(key: String): Long = (this[key] as? Number)?.toLong() ?: (this[key] as? String)?.toLongOrNull() ?: 0L
/** 站内的编号：标签、社团是数字，声优是字符串，统一成字符串。 */
fun Map<*, *>.idString(key: String = "id"): String? = when (val v = this[key]) {
    is Number -> v.toLong().toString()
    is String -> v.takeIf { it.isNotBlank() }
    else -> null
}
fun Map<*, *>.strings(key: String): List<String> = this[key].list().filterIsInstance<String>()
