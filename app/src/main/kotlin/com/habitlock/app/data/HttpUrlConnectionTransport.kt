package com.habitlock.app.data

import com.habitlock.core.net.HttpResponse
import com.habitlock.core.net.HttpTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** [HttpTransport] on the platform's HttpURLConnection; I/O failures surface as IOException. */
class HttpUrlConnectionTransport : HttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>) = execute("GET", url, headers, null)

    override suspend fun post(url: String, headers: Map<String, String>, body: String) = execute("POST", url, headers, body)

    private suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                HttpResponse(status, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val TIMEOUT_MS = 30_000
    }
}
