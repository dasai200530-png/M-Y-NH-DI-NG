package com.tetherlut.edit.drive

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException

/**
 * Minimal Google Drive v3 REST client. The access token goes only in the `Authorization` header; it never appears
 * in a URL or an error message. A 401 triggers exactly one forced token refresh and one retry.
 */
class DriveApi(
    private val transport: DriveTransport,
    private val tokens: TokenSource,
) {
    suspend fun createFolder(name: String, parentId: String?): String {
        val meta = buildJsonObject {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            if (parentId != null) put("parents", buildJsonArray { add(JsonPrimitive(parentId)) })
        }
        val resp = send("POST", "$API/files?fields=id", DriveBody.json(meta.toString()), META_TIMEOUT_MS)
        return requireId(resp)
    }

    suspend fun uploadNew(name: String, parentId: String, body: DriveBody): String {
        val meta = buildJsonObject {
            put("name", name)
            put("parents", buildJsonArray { add(JsonPrimitive(parentId)) })
        }
        val location = startResumable("POST", "$UPLOAD/files?uploadType=resumable&fields=id", meta.toString(), body)
        return requireId(send("PUT", location, body, UPLOAD_TIMEOUT_MS))
    }

    suspend fun replaceContent(fileId: String, body: DriveBody) {
        val location = startResumable("PATCH", "$UPLOAD/files/${enc(fileId)}?uploadType=resumable", null, body)
        send("PUT", location, body, UPLOAD_TIMEOUT_MS)
    }

    suspend fun copyInto(fileId: String, parentId: String, name: String): String {
        val meta = buildJsonObject {
            put("name", name)
            put("parents", buildJsonArray { add(JsonPrimitive(parentId)) })
        }
        val resp = send("POST", "$API/files/${enc(fileId)}/copy?fields=id", DriveBody.json(meta.toString()), META_TIMEOUT_MS)
        return requireId(resp)
    }

    suspend fun shareAnyoneReader(fileId: String) {
        val meta = buildJsonObject {
            put("role", "reader")
            put("type", "anyone")
        }
        send("POST", "$API/files/${enc(fileId)}/permissions", DriveBody.json(meta.toString()), META_TIMEOUT_MS)
    }

    /** A missing file (404) counts as deleted. */
    suspend fun delete(fileId: String) {
        try {
            send("DELETE", "$API/files/${enc(fileId)}", null, META_TIMEOUT_MS)
        } catch (e: DriveError.NotFound) {
            // already gone
        }
    }

    /** False when the file is missing or in the trash. */
    suspend fun exists(fileId: String): Boolean {
        val resp = try {
            send("GET", "$API/files/${enc(fileId)}?fields=id,trashed", null, META_TIMEOUT_MS)
        } catch (e: DriveError.NotFound) {
            return false
        }
        val obj = parseObject(resp.body)
        if (obj["id"].asStringOrNull().isNullOrEmpty()) throw DriveError.BadResponse()
        val trashed = (obj["trashed"] as? JsonPrimitive)?.booleanOrNull ?: false
        return !trashed
    }

    fun folderLink(folderId: String): String = "https://drive.google.com/drive/folders/$folderId"

    /** Step 1 of a resumable upload: returns the session URI from the `Location` header. */
    private suspend fun startResumable(method: String, url: String, metaJson: String?, body: DriveBody): String {
        val extra = mapOf(
            "X-Upload-Content-Type" to body.contentType,
            "X-Upload-Content-Length" to body.length.toString(),
        )
        val resp = send(method, url, DriveBody.json(metaJson ?: "{}"), META_TIMEOUT_MS, extra)
        val location = resp.header("Location")
        if (location.isNullOrBlank()) throw DriveError.BadResponse()
        return location
    }

    private suspend fun send(
        method: String,
        url: String,
        body: DriveBody?,
        timeoutMs: Int,
        extraHeaders: Map<String, String> = emptyMap(),
    ): DriveResponse {
        var forceRefresh = false
        while (true) {
            val token = fetchToken(forceRefresh)
            val headers = buildMap {
                putAll(extraHeaders)
                if (body != null) put("Content-Type", body.contentType)
                put("Authorization", "Bearer $token")
            }
            val resp = try {
                transport.execute(DriveRequest(method, url, headers, body), timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No message carried over: it could echo a header value, i.e. the token.
                throw DriveError.Network()
            }
            if (resp.code == 401) {
                if (forceRefresh) throw DriveError.NeedsSignIn()
                forceRefresh = true
                continue
            }
            if (resp.code in 200..299) return resp
            throw mapError(resp)
        }
    }

    private suspend fun fetchToken(forceRefresh: Boolean): String {
        val token = try {
            tokens.token(forceRefresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveError) {
            throw e
        } catch (e: Exception) {
            throw DriveError.Network()
        }
        if (token.isBlank()) throw DriveError.NeedsSignIn()
        return token
    }

    private fun mapError(resp: DriveResponse): DriveError {
        val reasons = errorReasons(resp.body)
        return when (resp.code) {
            403 -> when {
                "storageQuotaExceeded" in reasons -> DriveError.QuotaFull()
                reasons.any { it in RATE_LIMIT_REASONS } -> DriveError.RateLimited()
                else -> DriveError.Rejected(403)
            }
            404 -> DriveError.NotFound()
            429 -> DriveError.RateLimited()
            in 500..599 -> DriveError.Server()
            else -> DriveError.Rejected(resp.code)
        }
    }

    private fun errorReasons(body: String): Set<String> {
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } ?: return emptySet()
        val error = root["error"] as? JsonObject ?: return emptySet()
        val out = mutableSetOf<String>()
        (error["errors"] as? JsonArray)?.forEach { el ->
            (el as? JsonObject)?.get("reason").asStringOrNull()?.let(out::add)
        }
        return out
    }

    private fun requireId(resp: DriveResponse): String =
        parseObject(resp.body)["id"].asStringOrNull()?.takeIf { it.isNotEmpty() } ?: throw DriveError.BadResponse()

    private fun parseObject(text: String): JsonObject {
        val el = try {
            Json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw DriveError.BadResponse()
        } catch (e: IllegalArgumentException) {
            throw DriveError.BadResponse()
        }
        return el as? JsonObject ?: throw DriveError.BadResponse()
    }

    private fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /**
     * Only the `(String, String)` overload exists on API 28..32: `encode(String, Charset)` is API 33+ and D8 does not
     * backport it (lint does not look into this pure-JVM module), so never pass a `Charset` here.
     */
    private fun enc(id: String): String = URLEncoder.encode(id, "UTF-8").replace("+", "%20")

    companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private val RATE_LIMIT_REASONS = setOf(
            "rateLimitExceeded",
            "userRateLimitExceeded",
            "dailyLimitExceeded",
            "sharingRateLimitExceeded",
        )
        const val META_TIMEOUT_MS = 30_000
        const val UPLOAD_TIMEOUT_MS = 120_000
    }
}
