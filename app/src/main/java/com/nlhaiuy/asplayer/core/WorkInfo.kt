package com.nlhaiuy.asplayer.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** 其他语言版本在缓存里存成 "名称\t编号" 字符串（旧格式），保持兼容。 */
object EditionsSerializer : KSerializer<List<Pair<String, String>>> {
    private val delegate = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = delegate.descriptor
    override fun serialize(encoder: Encoder, value: List<Pair<String, String>>) =
        delegate.serialize(encoder, value.map { "${it.first}\t${it.second}" })
    override fun deserialize(decoder: Decoder): List<Pair<String, String>> =
        delegate.deserialize(decoder).mapNotNull {
            it.split('\t').takeIf { parts -> parts.size == 2 }?.let { parts -> parts[0] to parts[1] }
        }
}

/** DLsite 作品资料。 */
@Serializable
data class WorkInfo(
    val code: String = "",
    val title: String = "",
    val circle: String? = null,
    val voices: List<String> = emptyList(),
    val scenario: List<String> = emptyList(),
    val illust: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    @SerialName("date") val releaseDate: String? = null,
    @SerialName("age") val ageRating: String? = null,
    val series: String? = null,
    /** DLsite 的系列编号（SRI…）和系列里的作品数，用来列出同系列的其他作品。 */
    val seriesId: String? = null,
    val seriesCount: Int? = null,
    val intro: String? = null,
    @SerialName("cover") val coverUrl: String? = null,
    /** 其他语言版本：名称与作品编号。 */
    @Serializable(with = EditionsSerializer::class)
    val editions: List<Pair<String, String>> = emptyList(),
) {
    companion object {
        private fun absolute(url: String?) = url?.let { if (it.startsWith("//")) "https:$it" else it }

        private fun names(value: Any?): List<String> = value.list().mapNotNull { it.obj()?.str("name") }.distinct()

        // DLsite 接口结构不固定（creaters 可能是数组也可能是对象、genres 有两套字段），
        // 这里保留 Json 动态解析；缓存读写已是 @Serializable 类型化。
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
                    1L -> "general"
                    2L -> "r15"
                    3L -> "r18"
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
