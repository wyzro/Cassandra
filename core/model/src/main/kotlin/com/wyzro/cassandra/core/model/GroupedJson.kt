package com.wyzro.cassandra.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Accepts both the historical flat JSON object and a grouped object whose
 * group keys hold nested objects. Flat keys win over grouped keys so a
 * partially migrated document keeps its explicit values.
 */
fun flattenGroupedJson(
    root: JsonObject,
    groupKeys: Map<String, Set<String>>,
): Map<String, JsonElement> {
    val flat = linkedMapOf<String, JsonElement>()
    for ((group, keys) in groupKeys) {
        val nested = root[group] as? JsonObject ?: continue
        for ((key, value) in nested) {
            if (key in keys) flat[key] = value
        }
    }
    for ((key, value) in root) {
        if (key !in groupKeys) flat[key] = value
    }
    return flat
}
