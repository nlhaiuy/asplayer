package com.nlhaiuy.asplayer.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json as KotlinxJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder

/**
 * 类型化 JSON（@Serializable 模型用）：忽略未知字段，旧存档/接口多给字段不报错。
 * 结构动态或未知（DLsite product.json 的 creaters 可能是数组也可能是对象等）仍用下面的 [Json] 动态解析。
 */
val AppJson = KotlinxJson {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

/** 站内编号有时是数字、有时是字符串，统一读成字符串；空串/缺失为 null。 */
object FlexibleStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): String? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.content.takeIf { it.isNotBlank() && it != "null" }
    }

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }
}

/** 接口数字字段有时是小数（duration 123.45）或字符串，统一读成 Long；无法识别为 0。 */
object FlexibleLongSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleLong", PrimitiveKind.LONG)
    override fun deserialize(decoder: Decoder): Long {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeLong()
        val primitive = element as? JsonPrimitive ?: return 0L
        return primitive.longOrNull ?: primitive.doubleOrNull?.toLong()
            ?: primitive.content.toDoubleOrNull()?.toLong() ?: 0L
    }
    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
}

/** 接口小数有时是字符串，统一读成 Double；无法识别为 0。 */
object FlexibleDoubleSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleDouble", PrimitiveKind.DOUBLE)
    override fun deserialize(decoder: Decoder): Double {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeDouble()
        val primitive = element as? JsonPrimitive ?: return 0.0
        return primitive.doubleOrNull ?: primitive.content.toDoubleOrNull() ?: 0.0
    }
    override fun serialize(encoder: Encoder, value: Double) = encoder.encodeDouble(value)
}

/** 接口布尔有时是 0/1 或字符串，统一读成 Boolean。 */
object FlexibleBooleanSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleBoolean", PrimitiveKind.BOOLEAN)
    override fun deserialize(decoder: Decoder): Boolean {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeBoolean()
        val primitive = element as? JsonPrimitive ?: return false
        return primitive.booleanOrNull ?: (primitive.doubleOrNull?.let { it != 0.0 }
            ?: primitive.content.lowercase().let { it == "true" || it == "1" })
    }
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}

/**
 * JSON 读写（kotlinx.serialization）：对象为 Map，数组为 List，数字为 Long 或 Double。
 * 格式错误抛 IllegalArgumentException。
 */
object Json {
    fun parse(text: String): Any? = try {
        KotlinxJson.parseToJsonElement(text.trimStart('\uFEFF')).toValue()
    } catch (e: Exception) {
        throw IllegalArgumentException(e.message, e)
    }

    fun write(value: Any?): String = KotlinxJson.encodeToString(JsonElement.serializer(), value.toElement())

    private fun JsonElement.toValue(): Any? = when (this) {
        is JsonNull -> null
        is JsonObject -> entries.associateTo(LinkedHashMap()) { (key, value) -> key to value.toValue() }
        is JsonArray -> map { it.toValue() }
        is JsonPrimitive -> when {
            isString -> content
            booleanOrNull != null -> booleanOrNull
            longOrNull != null -> longOrNull
            else -> doubleOrNull ?: throw IllegalArgumentException("bad value: $content")
        }
    }

    private fun Any?.toElement(): JsonElement = when (this) {
        null -> JsonNull
        is String -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        is Int -> JsonPrimitive(this)
        is Long -> JsonPrimitive(this)
        is Number -> toDouble().takeIf { it.isFinite() }?.let(::JsonPrimitive) ?: JsonNull
        is Map<*, *> -> buildJsonObject {
            for ((key, value) in this@toElement) put(key.toString(), value.toElement())
        }
        is Iterable<*> -> buildJsonArray { for (item in this@toElement) add(item.toElement()) }
        else -> JsonPrimitive(toString())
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
