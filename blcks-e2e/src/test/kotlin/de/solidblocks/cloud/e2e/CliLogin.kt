package de.solidblocks.cloud.e2e

import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

/** What the provider hands back to start a device sign-in: a code, and where to approve it. */
data class DeviceAuthorization(
    val deviceCode: String,
    val userCode: String,
    val verificationUriComplete: String,
)

/**
 * The OAuth 2.0 device authorization grant that `blcks login` performs, driven from the test.
 *
 * These are the same four steps the CLI takes, in the same order and against the same endpoints:
 * read the discovery document, ask for a device code, poll while a person approves it in a browser,
 * then call the API with what comes back. Doing them here rather than running the go binary keeps
 * the go toolchain out of this module, and the part worth testing end to end is not the go code -
 * that has its own tests against a fake provider - but whether a real keycloak, the client that
 * terraform provisions, and the api's own token validation agree with each other.
 *
 * They did not, once: the api compared a token's `azp` against the console's client alone, so the
 * CLI signed in perfectly and was then refused by every endpoint it called.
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

    /** Asks for a device code, the way the CLI does when `blcks login` starts. */
    fun authorize(): DeviceAuthorization {
        val response = postForm(endpoints.device, mapOf("client_id" to clientId, "scope" to "openid"))
        val body = mapper.readTree(response.body())

        check(response.statusCode() == 200) {
            "the device authorization for '$clientId' failed with ${response.statusCode()}: ${response.body()}"
        }

        return DeviceAuthorization(
            deviceCode = body.path("device_code").asText(),
            userCode = body.path("user_code").asText(),
            // the url with the code already in it, which is the one the CLI prints
            verificationUriComplete = body.path("verification_uri_complete").asText(),
        )
    }

    /**
     * Polls the token endpoint until the sign-in is approved, and returns the access token.
     *
     * `authorization_pending` is not a failure - it is the answer for as long as nobody has
     * approved yet - so it is the one error that keeps the loop going.
     */
    fun awaitAccessToken(
        authorization: DeviceAuthorization,
        timeout: Duration = Duration.ofSeconds(60),
    ): String {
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
                return body.path("access_token").asText()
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
        val body = form.entries.joinToString("&") { "${it.key}=${it.value}" }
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
