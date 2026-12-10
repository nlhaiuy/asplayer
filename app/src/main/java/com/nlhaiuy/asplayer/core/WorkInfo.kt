package com.nlhaiuy.asplayer.core

/** DLsite 作品资料。 */
data class WorkInfo(
    val code: String,
    val title: String,
    val circle: String? = null,
    val voices: List<String> = emptyList(),
    val scenario: List<String> = emptyList(),
    val illust: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val releaseDate: String? = null,
    val ageRating: String? = null,
    val series: String? = null,
    /** DLsite 的系列编号（SRI…）和系列里的作品数，用来列出同系列的其他作品。 */
    val seriesId: String? = null,
    val seriesCount: Int? = null,
    val intro: String? = null,
    val coverUrl: String? = null,
    /** 其他语言版本：名称与作品编号。 */
    val editions: List<Pair<String, String>> = emptyList(),
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "code" to code, "title" to title, "circle" to circle, "voices" to voices,
        "scenario" to scenario, "illust" to illust, "tags" to tags, "date" to releaseDate,
        "age" to ageRating, "series" to series, "seriesId" to seriesId, "seriesCount" to seriesCount, "intro" to intro, "cover" to coverUrl,
        "editions" to editions.map { "${it.first}\t${it.second}" },
    )

    companion object {
        fun fromMap(m: Map<*, *>): WorkInfo? {
            val code = m.str("code") ?: return null
            return WorkInfo(
                code = code,
                title = m.str("title") ?: code,
                circle = m.str("circle"),
                voices = m.strings("voices"),
                scenario = m.strings("scenario"),
                illust = m.strings("illust"),
                tags = m.strings("tags"),
                releaseDate = m.str("date"),
                ageRating = m.str("age"),
                series = m.str("series"),
                seriesId = m.str("seriesId"),
                seriesCount = m.long("seriesCount").toInt().takeIf { it > 0 },
                intro = m.str("intro"),
                coverUrl = m.str("cover"),
                editions = m.strings("editions").mapNotNull {
                    it.split('\t').takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] }
                },
            )
        }

        private fun absolute(url: String?) = url?.let { if (it.startsWith("//")) "https:$it" else it }

        private fun names(value: Any?): List<String> = value.list().mapNotNull { it.obj()?.str("name") }.distinct()

        /** 解析 /api/=/product.json（返回数组）。作品不存在时返回 null。 */
        fun fromProductJson(code: String, text: String): WorkInfo? =
            Json.parse(text).list().firstOrNull().obj()?.let { fromItem(code, it) }

        /** 按系列编号查询（product.json?title_id=）：返回系列里的全部作品，新的在前。 */
        fun listFromProductJson(text: String): List<WorkInfo> =
            Json.parse(text).list().mapNotNull { it.obj() }.mapNotNull { item -> item.str("workno")?.let { fromItem(it, item) } }

        private fun fromItem(code: String, item: Map<*, *>): WorkInfo? {
            // 没有制作人员时 creaters 是空数组而不是对象
            val creators = item["creaters"].obj()
            val genres = item["genres_replaced"].list().ifEmpty { item["genres"].list() }
            return WorkInfo(
                code = code,
                title = item.str("work_name") ?: return null,
                circle = item.str("maker_name"),
                voices = names(creators?.get("voice_by")),
                scenario = names(creators?.get("scenario_by")),
                illust = names(creators?.get("illust_by")),
                tags = names(genres),
                releaseDate = item.str("regist_date")?.take(10),
                ageRating = when (item.long("age_category")) {
                    1L -> "全年龄"
                    2L -> "R15"
                    3L -> "R18"
                    else -> null
                },
                series = item.str("title_name"),
                seriesId = item.str("title_id"),
                seriesCount = item.long("title_work_count").toInt().takeIf { it > 0 },
                intro = item.str("intro_s"),
                coverUrl = absolute(item["image_main"].obj()?.str("url")),
                editions = item["language_editions"].list().mapNotNull { edition ->
                    val map = edition.obj() ?: return@mapNotNull null
                    val other = map.str("workno")?.takeIf { it != code } ?: return@mapNotNull null
                    (map.str("label") ?: map.str("lang") ?: other) to other
                }.distinctBy { it.second },
            )
        }

        /** 备用接口 /product/info/ajax：信息较少，但下架作品往往仍可查到。 */
        fun fromAjaxJson(code: String, text: String): WorkInfo? {
            val item = Json.parse(text).obj()?.get(code).obj() ?: return null
            return WorkInfo(
                code = code,
                title = item.str("work_name") ?: return null,
                coverUrl = absolute(item.str("work_image")),
                releaseDate = item.str("regist_date")?.take(10),
            )
        }
    }
}
