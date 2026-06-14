package io.pelle.blcks.e2e

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

/**
 * Minimal client for the Mailpit REST API (the local SMTP sink, web UI on :8025).
 * Used by the e2e test to read the registration email Keycloak sends.
 */
class Mailpit(private val baseUrl: String = "http://localhost:8025") {

    private val http = HttpClient.newHttpClient()
    private val mapper = ObjectMapper()

    /**
     * Polls until a message addressed to [recipient] is found, then returns the
     * Keycloak action-token link contained in its body.
     */
    fun awaitActionLink(recipient: String, timeoutMillis: Long = 30_000): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val messageId = findLatestMessageId(recipient)
            if (messageId != null) {
                val body = messageBody(messageId)
                val link = ACTION_LINK.find(body)?.value?.replace("&amp;", "&")
                if (link != null) return link
            }
            Thread.sleep(1_000)
        }
        error("No registration email with an action-token link for '$recipient' within ${timeoutMillis}ms")
    }

    private fun findLatestMessageId(recipient: String): String? {
        val query = URLEncoder.encode("to:$recipient", StandardCharsets.UTF_8)
        val response = get("/api/v1/search?query=$query")
        val messages = mapper.readTree(response).path("messages")
        return messages.firstOrNull()?.path("ID")?.asText()?.takeIf { it.isNotBlank() }
    }

    private fun messageBody(messageId: String): String {
        val node: JsonNode = mapper.readTree(get("/api/v1/message/$messageId"))
        return node.path("HTML").asText("") + "\n" + node.path("Text").asText("")
    }

    private fun get(path: String): String {
        val request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "GET $path returned ${response.statusCode()}" }
        return response.body()
    }

    private fun JsonNode.firstOrNull(): JsonNode? = if (isArray && size() > 0) get(0) else null

    companion object {
        private val ACTION_LINK = Regex("""https?://[^\s"'<>]*action-token[^\s"'<>]*""")
    }
}
