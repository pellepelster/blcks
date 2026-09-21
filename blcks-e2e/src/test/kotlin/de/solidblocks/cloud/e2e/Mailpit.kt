package de.solidblocks.cloud.e2e

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

/** One email in the sink: what it is called, and how to read or render it again. */
data class MailpitMessage(
    val id: String,
    val subject: String,
    val text: String,
)

/**
 * Minimal client for the Mailpit REST API (the local SMTP sink, web UI on :8025).
 * Used by the e2e test to read the registration email Keycloak sends.
 */
class Mailpit(
    private val baseUrl: String = "http://localhost:8025",
) {
    private val http = HttpClient.newHttpClient()
    private val mapper = ObjectMapper()

    fun awaitActionLink(
        recipient: String,
        subject: String? = null,
        timeoutMillis: Long = 30_000,
    ): String = awaitLink(recipient, subject, "an action-token link", timeoutMillis)

    /**
     * Polls until the forgot-password email for [recipient] is found, then returns its Keycloak
     * action-token link. Filtered by subject, because the reset link uses the same `action-token`
     * path as the registration email.
     */
    fun awaitResetPasswordLink(
        recipient: String,
        timeoutMillis: Long = 30_000,
    ): String = awaitLink(recipient, subject = "Reset your Solidblocks password", "a password-reset link", timeoutMillis)

    private fun awaitLink(
        recipient: String,
        subject: String?,
        what: String,
        timeoutMillis: Long,
    ): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val messageId = findLatestMessageId(recipient, subject)
            if (messageId != null) {
                val body = messageBody(messageId)
                val link = ACTION_LINK.find(body)?.value?.replace("&amp;", "&")
                if (link != null) return link
            }
            Thread.sleep(1_000)
        }
        error("No email with $what for '$recipient' within ${timeoutMillis}ms")
    }

    /**
     * Polls until [recipient] holds at least [count] emails, and answers how many there are then. A
     * resent email carries the same subject and link as the first, so only the number says a second
     * one arrived.
     */
    fun awaitMessageCount(
        recipient: String,
        count: Int,
        timeoutMillis: Long = 30_000,
    ): Int {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val found = messageCount(recipient)
            if (found >= count) return found
            Thread.sleep(1_000)
        }
        error("Fewer than $count emails for '$recipient' within ${timeoutMillis}ms")
    }

    /**
     * Polls until an email for [recipient] is in the sink, [subject] narrowing it when more than
     * one kind can arrive, and answers the newest one.
     */
    fun awaitMessage(
        recipient: String,
        subject: String? = null,
        timeoutMillis: Long = 30_000,
    ): MailpitMessage {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val messageId = findLatestMessageId(recipient, subject)
            if (messageId != null) {
                val node: JsonNode = mapper.readTree(get("/api/v1/message/$messageId"))
                return MailpitMessage(
                    id = messageId,
                    subject = node.path("Subject").asText(""),
                    text = node.path("Text").asText(""),
                )
            }
            Thread.sleep(1_000)
        }
        error("No email${subject?.let { " '$it'" } ?: ""} for '$recipient' within ${timeoutMillis}ms")
    }

    /**
     * Where Mailpit renders the html part of [messageId] on its own, with no surrounding web ui.
     * A browser opened on it shows the email as a reader gets it, which is what a screenshot of an
     * email is made from.
     */
    fun htmlUrl(messageId: String) = "$baseUrl/view/$messageId.html"

    private fun messageCount(recipient: String): Int {
        val query = URLEncoder.encode("to:$recipient", StandardCharsets.UTF_8)
        return mapper.readTree(get("/api/v1/search?query=$query")).path("messages").size()
    }

    private fun findLatestMessageId(
        recipient: String,
        subject: String?,
    ): String? {
        val rawQuery = "to:$recipient" + (subject?.let { " subject:\"$it\"" } ?: "")
        val query = URLEncoder.encode(rawQuery, StandardCharsets.UTF_8)
        val response = get("/api/v1/search?query=$query")
        val messages = mapper.readTree(response).path("messages")
        return messages
            .firstOrNull()
            ?.path("ID")
            ?.asText()
            ?.takeIf { it.isNotBlank() }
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
