package com.patronhubdevs.qrstudio.data.reputation

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Request/response bodies for the Safe Browsing v4 Lookup API (shapes unverified against the live service; see docs/DEPENDENCIES.md). */
object SafeBrowsingCodec {
    private val THREAT_TYPES = listOf("MALWARE", "SOCIAL_ENGINEERING", "UNWANTED_SOFTWARE", "POTENTIALLY_HARMFUL_APPLICATION")

    fun requestBody(url: String, clientVersion: String): String = buildJsonObject {
        put("client", buildJsonObject { put("clientId", "patronhubdevs-qrstudio"); put("clientVersion", clientVersion) })
        put("threatInfo", buildJsonObject {
            putJsonArray("threatTypes") { THREAT_TYPES.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("platformTypes") { add(JsonPrimitive("ANY_PLATFORM")) }
            putJsonArray("threatEntryTypes") { add(JsonPrimitive("URL")) }
            put("threatEntries", buildJsonArray { add(buildJsonObject { put("url", url) }) })
        })
    }.toString()

    /** Threat types from a response; empty when nothing matched; null when the body is not the expected shape. */
    fun parse(body: String): List<String>? = try {
        val root: JsonObject = Json.parseToJsonElement(body).jsonObject
        root["matches"]?.jsonArray?.map { it.jsonObject["threatType"]?.jsonPrimitive?.contentOrNull ?: "UNKNOWN" } ?: emptyList()
    } catch (e: SerializationException) { null } catch (e: IllegalArgumentException) { null } catch (e: IllegalStateException) { null }
}
