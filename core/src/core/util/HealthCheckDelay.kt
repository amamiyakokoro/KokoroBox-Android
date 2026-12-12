package com.amamiyakokoro.box.core.util

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Both local and root runtimes return the native JSON response. Zero means untested in the UI. */
fun decodeHealthCheckDelay(payload: String): Int {
    val response = try {
        Json.parseToJsonElement(payload) as? JsonObject
    } catch (_: SerializationException) {
        null
    }
    val delay = response?.get("delay") as? JsonPrimitive
    return delay?.intOrNull?.takeIf { it in 1..65534 } ?: -1
}
