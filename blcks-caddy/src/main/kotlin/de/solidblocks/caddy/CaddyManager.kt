package de.solidblocks.caddy

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.solidblocks.caddy.model.CaddyConfig
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class CaddyException(
    val status: Int,
    message: String,
) : RuntimeException("caddy admin api request failed ($status): $message")

class CaddyManager(
    adminUrl: String,
    private val httpClient: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(),
) {
    val adminUrl: String = adminUrl.trimEnd('/')

    private val mapper: ObjectMapper =
        jacksonObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    fun config(): CaddyConfig? {
        val body = execute(get("/config/"))
        return mapper.readValue(body, CaddyConfig::class.java)
    }

    fun load(config: CaddyConfig) {
        post("/load", mapper.writeValueAsString(config))
    }

    fun updateApps(config: CaddyConfig) {
        val apps = requireNotNull(config.apps) { "config has no apps to update" }
        post("/config/apps", mapper.writeValueAsString(apps))
    }

    fun updateLogging(config: CaddyConfig) {
        val logging = requireNotNull(config.logging) { "config has no logging to update" }
        post("/config/logging", mapper.writeValueAsString(logging))
    }

    private fun post(
        path: String,
        body: String,
    ) {
        execute(
            HttpRequest
                .newBuilder(URI.create("$adminUrl$path"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
        )
    }

    private fun get(path: String): HttpRequest = HttpRequest.newBuilder(URI.create("$adminUrl$path")).GET().build()

    private fun execute(request: HttpRequest): String {
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw CaddyException(response.statusCode(), response.body())
        }
        return response.body()
    }
}
