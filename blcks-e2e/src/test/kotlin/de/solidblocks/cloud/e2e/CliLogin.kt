package de.solidblocks.cloud.e2e

import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64

data class DeviceAuthorization(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val verificationUriComplete: String,
)

data class DeviceTokens(
    val accessToken: String,
    val refreshToken: String,
) {
    val refreshTokenType: String
        get() = claims(refreshToken).path("typ").asText()

    private fun claims(jwt: String) = ObjectMapper().readTree(Base64.getUrlDecoder().decode(jwt.split(".")[1]))
}

class CliLogin(
    private val clientId: String = "blcks-cli",
    private val realmUrl: String = "$KEYCLOAK_URL/realms/blcks",
) {
    private val http = HttpClient.newHttpClient()
    private val mapper = ObjectMapper()

    private val endpoints by lazy {
        val document = mapper.readTree(get("$realmUrl/.well-known/openid-configuration"))
        Endpoints(
            device = document.path("device_authorization_endpoint").asText(),
            token = document.path("token_endpoint").asText(),
        )
    }

    fun authorize(): DeviceAuthorization {
        val response = postForm(endpoints.device, mapOf("client_id" to clientId, "scope" to "openid offline_access"))
        val body = mapper.readTree(response.body())

        check(response.statusCode() == 200) {
            "the device authorization for '$clientId' failed with ${response.statusCode()}: ${response.body()}"
        }

        return DeviceAuthorization(
            deviceCode = body.path("device_code").asText(),
            userCode = body.path("user_code").asText(),
            verificationUri = body.path("verification_uri").asText(),
            verificationUriComplete = body.path("verification_uri_complete").asText(),
        )
    }

    fun awaitTokens(
        authorization: DeviceAuthorization,
        timeout: Duration = Duration.ofSeconds(60),
    ): DeviceTokens {
        val deadline = Instant.now().plus(timeout)

        while (Instant.now().isBefore(deadline)) {
            val response =
                postForm(
                    endpoints.token,
                    mapOf(
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                        "device_code" to authorization.deviceCode,
                        "client_id" to clientId,
                    ),
                )

            val body = mapper.readTree(response.body())
            if (response.statusCode() == 200) {
                return DeviceTokens(
                    accessToken = body.path("access_token").asText(),
                    refreshToken = body.path("refresh_token").asText(),
                )
            }

            val error = body.path("error").asText()
            check(error == "authorization_pending" || error == "slow_down") {
                "the device sign-in failed with '$error': ${response.body()}"
            }

            Thread.sleep(POLL_INTERVAL_MILLIS)
        }

        throw IllegalStateException("the device sign-in was not approved within $timeout")
    }

    fun apiStatus(
        path: String,
        accessToken: String,
    ): Int {
        val request =
            HttpRequest
                .newBuilder(URI.create("$API_URL$path"))
                .header("Authorization", "Bearer $accessToken")
                .GET()
                .build()

        return http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()
    }

    private fun get(url: String): String =
        http
            .send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            ).body()

    private fun postForm(
        url: String,
        form: Map<String, String>,
    ): HttpResponse<String> {
        val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }
        val request =
            HttpRequest
                .newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()

        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private data class Endpoints(
        val device: String,
        val token: String,
    )

    private companion object {
        const val POLL_INTERVAL_MILLIS = 1000L
    }
}
