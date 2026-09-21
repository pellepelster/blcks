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

/** What the provider hands back to start a device sign-in: a code, and where to approve it. */
data class DeviceAuthorization(
    val deviceCode: String,
    val userCode: String,
    /** The address without the code, where keycloak asks for the code first. */
    val verificationUri: String,
    val verificationUriComplete: String,
)

/** What an approved device sign-in yields: the token for the api, and the one that renews it. */
data class DeviceTokens(
    val accessToken: String,
    val refreshToken: String,
) {
    /** The `typ` claim of the refresh token: `Offline` for an offline session, `Refresh` otherwise. */
    val refreshTokenType: String
        get() = claims(refreshToken).path("typ").asText()

    private fun claims(jwt: String) = ObjectMapper().readTree(Base64.getUrlDecoder().decode(jwt.split(".")[1]))
}

/**
 * The OAuth 2.0 device authorization grant `blcks-cli auth login` performs, driven from the test.
 *
 * The same four steps the CLI takes, in order and against the same endpoints: read the discovery
 * document, ask for a device code, poll while a person approves it, then call the API. Doing them
 * here keeps the go toolchain out of this module, and what is worth testing is whether a real
 * keycloak, the client terraform provisions and the api's token validation agree.
 *
 * They did not, once: the api compared a token's `azp` against the console's client alone.
 */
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

    /**
     * Asks for a device code, the way the CLI does when `blcks-cli auth login` starts: with
     * `offline_access`, so the sign-in lands in an offline session and outlives the console's.
     */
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
            // the url with the code already in it, which is the one the CLI prints
            verificationUriComplete = body.path("verification_uri_complete").asText(),
        )
    }

    /**
     * Polls the token endpoint until the sign-in is approved, and returns the tokens.
     * `authorization_pending` is the answer while nobody has approved, so it keeps the loop going.
     */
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

    /** The status the api answers a GET to [path] with, using [accessToken] as a bearer token. */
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
