package com.tetherlut.edit.drive

import java.io.InputStream

/** A request body that can be (re)opened as a stream, so large photos are never held in memory and can be resent. */
class DriveBody(val contentType: String, val length: Long, val open: () -> InputStream) {
    override fun toString(): String = "DriveBody($contentType, $length bytes)"

    companion object {
        fun json(text: String): DriveBody {
            val bytes = text.toByteArray(Charsets.UTF_8)
            return DriveBody("application/json; charset=UTF-8", bytes.size.toLong()) { bytes.inputStream() }
        }
    }
}

data class DriveRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: DriveBody?,
) {
    // Headers carry the bearer token: never print them.
    override fun toString(): String = "DriveRequest($method)"
}

data class DriveResponse(val code: Int, val headers: Map<String, String>, val body: String) {
    /** Case-insensitive header lookup. */
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    override fun toString(): String = "DriveResponse($code)"
}

/** Network errors are thrown as [java.io.IOException]. */
fun interface DriveTransport {
    suspend fun execute(req: DriveRequest, timeoutMs: Int): DriveResponse
}

/** Supplies OAuth access tokens; throws [DriveError.NeedsSignIn] when the user must act. */
fun interface TokenSource {
    suspend fun token(forceRefresh: Boolean): String
}
