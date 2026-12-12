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

/**
 * JSON 读写（kotlinx.serialization）：对象为 Map，数组为 List，数字为 Long 或 Double。
 * 格式错误抛 IllegalArgumentException。
 */
object Json {
    fun parse(text: String): Any? = try {
        KotlinxJson.parseToJsonElement(text.trimStart('﻿')).toValue()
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
