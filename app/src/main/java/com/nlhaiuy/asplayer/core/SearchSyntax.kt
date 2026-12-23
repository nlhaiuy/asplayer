package com.nlhaiuy.asplayer.core

/** 搜索里的一个词条：kind 为 tag、va、circle、kw、code 或 null（普通关键词）；exclude 表示排除；[id] 是站内条件 id（EMOE 高级搜索用，芯片不显示）。 */
data class Term(val kind: String?, val value: String, val exclude: Boolean = false, val id: String? = null)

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
 * EMOE 条件芯片在名称后用 \u001F 分隔带站内 id（`$tag:名称\u001F268$`），显示与匹配只用名称。
 */
object SearchSyntax {
    private val pattern = Regex("""\$(-?)(tag|va|circle|kw|code):([^$]*)\$|(\S+)""")

    /** 带类型的词条（`$tag:名称$`、`$-va:名称$`……）：搜索框里把它们显示成可删除的芯片。 */
    private val typed = Regex("""\$-?(?:tag|va|circle|kw|code):[^$]*\$""")

    /** 文本里带类型的词条，按出现顺序。 */
    fun typedTokens(text: String): List<String> = typed.findAll(text).map { it.value }.toList()

    /** 去掉带类型的词条后剩下的普通文字（只去掉开头的空白，末尾的空格留着，方便接着输入）。 */
    fun plainText(text: String): String = typed.replace(text, "").trimStart()

    /** 把带类型的词条和普通文字重新拼成一段搜索文本。 */
    fun compose(typedTokens: List<String>, plain: String): String =
        if (typedTokens.isEmpty()) plain else typedTokens.joinToString(" ") + if (plain.isEmpty()) "" else " $plain"

    /** 从文本里去掉一个词条（第一处）。 */
    fun remove(text: String, token: String): String = compose(typedTokens(text).toMutableList().also { it.remove(token) }, plainText(text))

    fun parse(text: String): List<Term> = pattern.findAll(text).mapNotNull { m ->
        val kind = m.groupValues[2]
        if (kind.isNotEmpty()) {
            val raw = m.groupValues[3]
            Term(
                kind,
                raw.substringBefore('\u001F').trim(),
                m.groupValues[1] == "-",
                raw.substringAfter('\u001F', "").trim().ifEmpty { null },
            )
        } else {
            val word = m.groupValues[4]
            if (word.length > 1 && word.startsWith("-")) Term(null, word.drop(1), true) else Term(null, word)
        }
    }.filter { it.value.isNotEmpty() }.toList()

    fun token(kind: String, name: String) = "\$$kind:$name\$"

    /** 带站内 id 的条件芯片（EMOE 高级搜索）；id 为空时与普通词条一样。 */
    fun token(kind: String, name: String, id: String?) =
        if (id.isNullOrBlank()) token(kind, name) else "\$$kind:$name\u001F$id\$"

    /** 在已有文本后面追加一个条件，已经有就不重复。 */
    fun append(text: String, kind: String, name: String): String = append(text, kind, name, null)

    fun append(text: String, kind: String, name: String, id: String?): String {
        val token = token(kind, name, id)
        return if (typedTokens(text).any { it == token }) text else (text.trim() + " " + token).trim()
    }

    /** 词条文本里有没有这个类型的这个名称（不分大小写；排除标记不影响）。 */
    fun hasTerm(text: String, kind: String, name: String): Boolean =
        parse(text).any { it.kind == kind && it.value.equals(name, true) }

    /** 黑白名单词条判定：同类型且 id 相同；芯片没带 id 时按名称认已有词条（取消屏蔽用）。 */
    fun hasRuleTerm(text: String, kind: String, name: String, id: String = ""): Boolean =
        parse(text).any {
            it.kind == kind && ((id.isNotBlank() && it.id == id) || it.value.equals(name, true))
        }

    /** 黑白名单只认标签/声优/社团词条；普通关键词等其余词条一律剥掉。 */
    fun onlyRuleTerms(text: String): String =
        tokens(text).filter { token ->
            parse(token).firstOrNull()?.kind in setOf("tag", "va", "circle")
        }.joinToString(" ")

    /** 设置页显示用：剥掉 id 后缀与普通关键词，只剩 $类型:名称$。 */
    fun displayRuleTerms(text: String): String =
        parse(onlyRuleTerms(text)).joinToString(" ") { token(it.kind!!, it.value) }

    /** 从词条文本里去掉这个类型的这个名称（全部同名条目），其余词条原样保留。 */
    fun removeTerm(text: String, kind: String, name: String): String =
        tokens(text).filterNot { t ->
            parse(t).any { it.kind == kind && it.value.equals(name, true) }
        }.joinToString(" ")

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

    /** 把一段词条文本拆成一个个原样的词条（`$tag:a b$` 这种带空格的算一个）。 */
    fun tokens(text: String): List<String> = pattern.findAll(text).map { it.value }.toList()

    /**
     * 设置编辑保存的合并：编辑弹窗打开期间云端可能改了同一名单（[current] 已不是打开时的 [base]），
     * 只把草稿相对 [base] 的增删套到 [current] 上，不整段覆盖复活云端已删词条。
     */
    fun mergeEdit(base: String, draft: String, current: String): String {
        val baseTokens = tokens(base)
        val draftTokens = tokens(draft)
        val removed = baseTokens.filter { it !in draftTokens }.toSet()
        val added = draftTokens.filter { it !in baseTokens }
        val kept = tokens(current).filter { it !in removed }
        return (kept + added.filter { it !in kept }).joinToString(" ")
    }

    /** 合并两段词条文本，去重、保持先后顺序。 */
    fun union(a: String, b: String): String = (tokens(a) + tokens(b)).distinct().joinToString(" ")

    /**
     * 黑白名单过滤（只在 ASMRONE 用）：先看白名单，命中保留；否则命中黑名单屏蔽。
     * 标签、社团按数字 id、声优按 uuid 精确匹配；没解析到 id 的词条不参与、不保留。
     * 普通关键词不参与。
     */
    fun blockedById(
        block: List<Term>, allow: List<Term>,
        tagIds: Collection<String>, circleId: String?, voiceIds: Collection<String>,
    ): Boolean {
        fun hitRule(term: Term): Boolean {
            val id = term.id?.takeIf { it.isNotBlank() } ?: return false
            return when (term.kind) {
                "tag" -> id in tagIds
                "circle" -> id == circleId
                "va" -> id in voiceIds
                else -> false
            }
        }
        if (block.none { it.kind in setOf("tag", "va", "circle") }) return false
        if (allow.any(::hitRule)) return false
        return block.any(::hitRule)
    }

    /**
     * 预解析的黑白名单（审计 42）：规则文本只解析一次，逐作品判定复用同一份
     * 词条表，不再每部作品重跑正则解析。判定语义与 [blockedById] 完全一致
     * （白名单优先、只认带 id 的标签/声优/社团词条）。
     */
    class RuleFilter(block: String, allow: String) {
        private val blockTerms: List<Term> = parse(block)
        private val allowTerms: List<Term> = parse(allow)

        fun blocked(
            tagIds: Collection<String>, circleId: String?, voiceIds: Collection<String>,
        ): Boolean = blockedById(blockTerms, allowTerms, tagIds, circleId, voiceIds)
    }

    /** 黑白名单只过滤 ASMRONE 分区，其他分区一律不屏蔽。 */
    fun ruleAppliesTo(partition: String): Boolean = partition == "asmr"

    /**
     * 旧版把“例外”写在屏蔽关键词里（带排除标记的词条）。拆成 (黑名单, 白名单)：
     * 排除词条去掉标记后归白名单。
     */
    fun splitLegacy(text: String): Pair<String, String> {
        val block = mutableListOf<String>()
        val allow = mutableListOf<String>()
        tokens(text).forEach { t ->
            when {
                t.startsWith("\$-") -> allow += "\$" + t.drop(2)
                t.length > 1 && t.startsWith("-") && !t.startsWith("\$") -> allow += t.drop(1)
                else -> block += t
            }
        }
        return block.joinToString(" ") to allow.joinToString(" ")
    }
}

/**
 * 黑白名单的一条：类型 + 名称 + 站内 id（标签/社团数字 id、声优 uuid）。
 * 身份是类型+id，名称只是显示；编辑器草稿就是条目集合，不再是文本。
 */
data class RuleTerm(val kind: String, val name: String, val id: String) {
    val key: String get() = "$kind#$id"
}

object RuleTerms {
    private val kinds = setOf("tag", "va", "circle")

    /** 从已存词条文本读条目：只认标签/声优/社团且带 id 的，按身份去重保序。 */
    fun parseStored(text: String): List<RuleTerm> =
        SearchSyntax.parse(text)
            .filter { it.kind in kinds && !it.id.isNullOrBlank() }
            .map { RuleTerm(it.kind!!, it.value, it.id!!) }
            .distinctBy { it.key }

    /** 条目写回已存词条文本（存储/同步格式不变）。 */
    fun encode(terms: List<RuleTerm>): String =
        terms.distinctBy { it.key }.joinToString(" ") { SearchSyntax.token(it.kind, it.name, it.id) }

    /** 加入一条，已有同身份不重复加。 */
    fun add(terms: List<RuleTerm>, term: RuleTerm): List<RuleTerm> =
        if (terms.any { it.key == term.key }) terms else terms + term

    fun remove(terms: List<RuleTerm>, term: RuleTerm): List<RuleTerm> =
        terms.filterNot { it.key == term.key }

    /**
     * 保存合并：编辑期间云端可能改了同一名单（[current] 已不是打开时的 [base]），
     * 只把草稿相对 [base] 的增删按身份套到 [current] 上，不整段覆盖。
     */
    fun merge(base: List<RuleTerm>, draft: List<RuleTerm>, current: List<RuleTerm>): List<RuleTerm> {
        val draftKeys = draft.map { it.key }.toSet()
        val baseKeys = base.map { it.key }.toSet()
        val removed = baseKeys - draftKeys
        val kept = current.filterNot { it.key in removed }
        val keptKeys = kept.map { it.key }.toSet()
        return kept + draft.filter { it.key !in baseKeys && it.key !in keptKeys }
    }

    /**
     * 手打完整名称加入时在目录里精确查找：返回全部同名条目（可能跨类型同名），
     * 调用方按 0/1/多条决定提示或加入。也认旧写法 `$tag:名称$`，此时限定类型。
     */
    fun resolveTyped(catalog: List<CatalogItem>, typed: String): List<RuleTerm> {
        val text = typed.trim()
        if (text.isEmpty()) return emptyList()
        val parsed = SearchSyntax.parse(text).singleOrNull()
        val kind = parsed?.kind?.takeIf { it in kinds }
        val name = if (kind != null) parsed.value else text
        return catalog
            .filter { it.kind in kinds && it.id.isNotBlank() && it.name.equals(name, true) }
            .filter { kind == null || it.kind == kind }
            .map { RuleTerm(it.kind, it.name, it.id) }
            .distinctBy { it.key }
    }
}
