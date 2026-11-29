package me.drew.flai.mcp.schema

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

fun jsonValue(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to jsonValue(it.value) })
    is Iterable<*> -> JsonArray(value.map(::jsonValue))
    else -> throw IllegalArgumentException("Unsupported JSON value: ${value::class.simpleName}")
}

fun JsonElement.toValue(): Any? = when (this) {
    JsonNull -> null
    is JsonObject -> entries.associate { it.key to it.value.toValue() }
    is JsonArray -> map { it.toValue() }
    is JsonPrimitive -> when {
        isString -> content
        booleanOrNull != null -> booleanOrNull
        longOrNull != null -> longOrNull
        else -> doubleOrNull ?: throw IllegalArgumentException("Invalid JSON number")
    }
}

fun jsonObject(vararg properties: Pair<String, Any?>): JsonObject = jsonValue(properties.toMap()) as JsonObject

fun JsonObject.string(name: String): String = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
    ?: throw IllegalArgumentException("'$name' must be a string")

fun JsonObject.optionalString(name: String): String? = if (containsKey(name)) {
    string(name)
} else {
    null
}
