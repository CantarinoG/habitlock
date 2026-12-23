package com.habitlock.core.net

data class HttpResponse(val status: Int, val body: String)

/**
 * Minimal HTTP abstraction so `core` needs no platform networking. Implementations throw
 * [java.io.IOException] when the network is unreachable or the request times out.
 */
interface HttpTransport {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse
    suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResponse
}
