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

/**
 * Client for the Caddy admin API (https://caddyserver.com/docs/api); the only code
 * that talks to the Caddy endpoint. [adminUrl] is the admin address, e.g.
 * `http://localhost:2019`.
 */
class CaddyManager(
    adminUrl: String,
    // HTTP/1.1: the admin endpoint closes connections on the default h2c upgrade attempt
    private val httpClient: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(),
) {
    val adminUrl: String = adminUrl.trimEnd('/')

    // the model is a typed subset of caddy's schema, so unknown fields must not fail reads
    private val mapper: ObjectMapper =
        jacksonObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    /** The currently active config, or `null` when none is loaded. */
    fun config(): CaddyConfig? {
        val body = execute(get("/config/"))
        return mapper.readValue(body, CaddyConfig::class.java)
    }

    /**
     * Replaces the active config atomically (`POST /load`). Beware: this replaces the
     * admin endpoint config as well — a [config] without an `admin` block resets the
     * admin API to its loopback default. Prefer [updateApps] to reconfigure serving
     * without touching the admin endpoint.
     */
    fun load(config: CaddyConfig) {
        post("/load", mapper.writeValueAsString(config))
    }

    /** Replaces only the `apps` subtree (`POST /config/apps`), leaving the admin endpoint untouched. */
    fun updateApps(config: CaddyConfig) {
        val apps = requireNotNull(config.apps) { "config has no apps to update" }
        post("/config/apps", mapper.writeValueAsString(apps))
    }

    /**
     * Replaces only the `logging` subtree (`POST /config/logging`). Logging sits next to
     * `apps`, not inside it, so [updateApps] does not carry it — both have to be pushed
     * for a config built with an access log to take effect.
     */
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
