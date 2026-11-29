package me.drew.flai.mcp.schema

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Checks the JSON Schema subset used by this server's published schemas at the delivery boundary. */
object SchemaValidator {
    fun validate(value: JsonElement, schema: JsonObject, path: String = "arguments") {
        val alternatives = schema["oneOf"] as? JsonArray
        if (alternatives != null) {
            val matches = alternatives.count { alternative ->
                try {
                    validate(value, alternative as JsonObject, path)
                    true
                } catch (exception: IllegalArgumentException) {
                    false
                }
            }
            require(matches == 1) { "$path must match one supported definition; use flai_describe_gate_types for gate schemas" }
            return
        }
        val type = (schema["type"] as? JsonPrimitive)?.content
        val primitive = value as? JsonPrimitive
        val number = primitive?.takeUnless { it.isString }?.doubleOrNull
        val matches = when (type) {
            null -> true
            "object" -> value is JsonObject
            "array" -> value is JsonArray
            "string" -> primitive?.isString == true
            "boolean" -> primitive?.takeUnless { it.isString }?.booleanOrNull != null
            "number" -> number != null && number.isFinite()
            "integer" -> number != null && number.isFinite() && number % 1.0 == 0.0
            else -> false
        }
        require(matches) { "$path must be $type" }
        val choices = schema["enum"] as? JsonArray
        require(choices == null || value in choices) { "$path must be one of $choices" }
        if (value is JsonObject) {
            val required = schema["required"] as? JsonArray
            required?.forEach { field -> require(value.containsKey(field.jsonPrimitive.content)) { "$path is missing '${field.jsonPrimitive.content}'" } }
            val properties = schema["properties"] as? JsonObject ?: JsonObject(emptyMap())
            val additional = schema["additionalProperties"]
            value.forEach { (name, child) ->
                val childSchema = properties[name] as? JsonObject ?: additional as? JsonObject
                require(name in properties || additional != JsonPrimitive(false)) { "Unknown field $path.$name" }
                if (childSchema != null) {
                    validate(child, childSchema, "$path.$name")
                }
            }
        }
        if (value is JsonArray) {
            val itemSchema = schema["items"] as? JsonObject
            if (itemSchema != null) {
                value.forEachIndexed { index, item -> validate(item, itemSchema, "$path[$index]") }
            }
            val minimum = schema["minItems"]?.jsonPrimitive?.content?.toInt()
            require(minimum == null || value.size >= minimum) { "$path needs at least $minimum items" }
        }
        if (primitive?.isString == true) {
            val minimum = schema["minLength"]?.jsonPrimitive?.content?.toInt()
            require(minimum == null || primitive.content.length >= minimum) { "$path must not be empty" }
        }
        if (number != null) {
            val minimum = schema["minimum"]?.jsonPrimitive?.doubleOrNull
            val maximum = schema["maximum"]?.jsonPrimitive?.doubleOrNull
            require(minimum == null || number >= minimum) { "$path must be at least $minimum" }
            require(maximum == null || number <= maximum) { "$path must be at most $maximum" }
        }
    }
}
