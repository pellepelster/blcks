package de.solidblocks.cloud.controller.testsupport

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublisher
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.util.UUID

data class ApiResponse(
    val status: Int,
    val body: String,
) {
    fun json(): JsonNode = ObjectMapper().readTree(body)

    /** Fails with the server's own message rather than a bare status, which is what a test needs. */
    fun successful(): ApiResponse {
        check(status in 200..299) { "expected a successful response but got $status: $body" }
        return this
    }
}

/** A response that is not text, read as the bytes it is rather than through a decoder. */
class BinaryApiResponse(
    val status: Int,
    val bytes: ByteArray,
) {
    fun successful(): BinaryApiResponse {
        check(status in 200..299) { "expected a successful response but got $status" }
        return this
    }
}

/**
 * Calls the api the way a client does: over http, with an Authorization header the real filter
 * chain has to accept. Deliberately thin - no generated client, so a test states the wire format
 * it expects rather than inheriting it.
 *
 * [authorization] is asked for the header per request rather than once, because a bearer token
 * expires: a deployment integration test polls the same client for as long as a machine takes to
 * come up, which is longer than any sensible token lives. A real client refreshes in the same
 * place, and one that did not would see the same 401 half way through.
 */
class ApiClient(
    private val baseUrl: String,
    private val authorization: () -> String,
) {
    /**
     * For a header that never changes - the admin token, or a token a test minted itself to assert
     * how the filter chain answers it.
     */
    constructor(baseUrl: String, authorization: String) : this(baseUrl, { authorization })

    private val client: HttpClient = HttpClient.newHttpClient()

    private val mapper = ObjectMapper()

    fun get(path: String): ApiResponse = send(request(path).GET())

    fun delete(path: String): ApiResponse = send(request(path).DELETE())

    /** For a download rather than a document: an archive read as a string would not survive it. */
    fun getBytes(path: String): BinaryApiResponse {
        val response = client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        return BinaryApiResponse(response.statusCode(), response.body())
    }

    fun post(
        path: String,
        body: Any,
    ): ApiResponse = send(request(path).header("Content-Type", "application/json").POST(json(body)))

    fun put(
        path: String,
        body: Any,
    ): ApiResponse = send(request(path).header("Content-Type", "application/json").PUT(json(body)))

    /** Multipart upload of [bytes] under the part name the artifact endpoint expects. */
    fun postFile(
        path: String,
        partName: String,
        filename: String,
        contentType: String,
        bytes: ByteArray,
    ): ApiResponse {
        val boundary = "boundary-${UUID.randomUUID()}"
        val prologue =
            (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"$partName\"; filename=\"$filename\"\r\n" +
                    "Content-Type: $contentType\r\n\r\n"
            ).toByteArray()
        val epilogue = "\r\n--$boundary--\r\n".toByteArray()

        return send(
            request(path)
                .header("Content-Type", "multipart/form-data; boundary=$boundary")
                .POST(BodyPublishers.ofByteArrays(listOf(prologue, bytes, epilogue))),
        )
    }

    private fun request(path: String) =
        HttpRequest
            .newBuilder(URI.create("$baseUrl$path"))
            .header("Authorization", authorization())

    private fun json(body: Any): BodyPublisher = BodyPublishers.ofString(mapper.writeValueAsString(body))

    private fun send(builder: HttpRequest.Builder): ApiResponse {
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return ApiResponse(response.statusCode(), response.body())
    }
}
