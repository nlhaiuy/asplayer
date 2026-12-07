package com.nlhaiuy.asplayer.core

/** 搜索里的一个词条：kind 为 tag、va、circle 或 null（普通关键词）；exclude 表示排除。 */
data class Term(val kind: String?, val value: String, val exclude: Boolean = false)

/** 用来匹配词条的作品字段。 */
data class Fields(
    val title: String,
    val code: String?,
    val circle: String?,
    val voices: List<String>,
    val tags: List<String>,
    val extra: List<String> = emptyList(),
)

/**
 * 搜索语法，在线搜索、本地搜索和屏蔽关键词共用：
 * 空格分隔多个词条；`$tag:名称$`、`$va:名称$`、`$circle:名称$` 指定类型；`$-tag:名称$` 或 `-关键词` 表示排除。
 */
object SearchSyntax {
    private val pattern = Regex("""\$(-?)(tag|va|circle):([^$]*)\$|(\S+)""")

    fun parse(text: String): List<Term> = pattern.findAll(text).mapNotNull { m ->
        val kind = m.groupValues[2]
        if (kind.isNotEmpty()) {
            Term(kind, m.groupValues[3].trim(), m.groupValues[1] == "-")
        } else {
            val word = m.groupValues[4]
            if (word.length > 1 && word.startsWith("-")) Term(null, word.drop(1), true) else Term(null, word)
        }
    }.filter { it.value.isNotEmpty() }.toList()

    fun token(kind: String, name: String) = "\$$kind:$name\$"

    /** 在已有文本后面追加一个条件，已经有就不重复。 */
    fun append(text: String, kind: String, name: String): String {
        val token = token(kind, name)
        return if (text.split(Regex("\\s+")).any { it == token }) text else (text.trim() + " " + token).trim()
    }

    private fun hit(term: Term, f: Fields, exact: Boolean): Boolean {
        fun eq(value: String?) = value != null && if (exact) value.equals(term.value, true) else value.contains(term.value, true)
        return when (term.kind) {
            "tag" -> f.tags.any(::eq)
            "va" -> f.voices.any(::eq)
            "circle" -> eq(f.circle)
            else -> eq(f.title) || eq(f.code) || eq(f.circle) || f.voices.any(::eq) || f.tags.any(::eq) || f.extra.any(::eq)
        }
    }

    /** 所有普通词条都命中，且没有命中任何排除词条。 */
    fun matches(terms: List<Term>, f: Fields): Boolean =
        terms.all { hit(it, f, exact = false) != it.exclude }

    /**
     * 屏蔽：命中任何一个词条就屏蔽（标签、声优、社团按名称完全匹配）。
     * 带排除标记的词条（`$-tag:名称$`、`-关键词`）是例外：作品命中其中任何一个就不屏蔽。
     */
    fun blocked(terms: List<Term>, f: Fields): Boolean {
        if (terms.any { it.exclude && hit(it, f, exact = it.kind != null) }) return false
        return terms.any { !it.exclude && hit(it, f, exact = it.kind != null) }
    }
}
