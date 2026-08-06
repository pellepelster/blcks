package de.solidblocks.cloud.model.configuration

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal fun Any?.toJsonElement(): JsonElement =
    when (this) {
        null -> JsonNull
        is String -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        is Number -> JsonPrimitive(this)
        is Map<*, *> ->
            JsonObject(
                entries.associate { (key, value) ->
                    (key as? String ?: throw IllegalArgumentException("configuration map keys must be strings")) to
                        value.toJsonElement()
                },
            )
        is List<*> -> JsonArray(map { it.toJsonElement() })
        else -> throw IllegalArgumentException("unsupported configuration value type ${this::class}")
    }

internal fun JsonElement.toPlainValue(): Any? =
    when (this) {
        is JsonNull -> null
        // probe order matters: booleans before numbers, ints before longs before doubles
        is JsonPrimitive ->
            if (isString) content else booleanOrNull ?: intOrNull ?: longOrNull ?: doubleOrNull ?: content
        is JsonObject -> mapValues { it.value.toPlainValue() }
        is JsonArray -> map { it.toPlainValue() }
    }
