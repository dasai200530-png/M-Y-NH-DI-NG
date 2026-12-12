package com.tetherlut.edit.ai

data class HttpResponse(val code: Int, val body: String)

/** Injected so tests use canned responses. Network failures must be thrown as [java.io.IOException]. */
fun interface HttpTransport {
    suspend fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): HttpResponse
}
