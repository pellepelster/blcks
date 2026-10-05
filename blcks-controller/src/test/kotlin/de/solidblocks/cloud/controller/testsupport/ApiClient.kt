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

    fun successful(): ApiResponse {
        check(status in 200..299) { "expected a successful response but got $status: $body" }
        return this
    }
}

class BinaryApiResponse(
    val status: Int,
    val bytes: ByteArray,
) {
    fun successful(): BinaryApiResponse {
        check(status in 200..299) { "expected a successful response but got $status" }
        return this
    }
}

class ApiClient(
    private val baseUrl: String,
    private val authorization: () -> String,
) {
    constructor(baseUrl: String, authorization: String) : this(baseUrl, { authorization })

    private val client: HttpClient = HttpClient.newHttpClient()

    private val mapper = ObjectMapper()

    fun get(path: String): ApiResponse = send(request(path).GET())

    fun delete(path: String): ApiResponse = send(request(path).DELETE())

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
                .POST(BodyPublishers.ofByteArray(prologue + bytes + epilogue)),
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
