package de.solidblocks.cloud.admin.cli.auth

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64

@JsonIgnoreProperties(ignoreUnknown = true)
data class DeviceAuthorization(
    @JsonProperty("device_code") val deviceCode: String,
    @JsonProperty("user_code") val userCode: String,
    @JsonProperty("verification_uri") val verificationUri: String,
    @JsonProperty("verification_uri_complete") val verificationUriComplete: String,
    @JsonProperty("expires_in") val expiresInSeconds: Long,
    @JsonProperty("interval") val intervalSeconds: Long = 5,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DeviceTokens(
    @JsonProperty("access_token") val accessToken: String,
    @JsonProperty("refresh_token") val refreshToken: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class TokenError(
    @JsonProperty("error") val error: String? = null,
    @JsonProperty("error_description") val errorDescription: String? = null,
)

class DeviceFlowException(
    message: String,
) : RuntimeException(message)

/**
 * Minimal OAuth 2.0 Device Authorization Grant (RFC 8628) client for Keycloak: [start] requests a
 * device authorization, the user approves it in the browser, and [awaitTokens] polls the token
 * endpoint until the tokens are issued. [sleep] is injectable so tests can poll without waiting.
 */
class KeycloakDeviceFlow(
    private val serverUrl: String,
    private val realm: String,
    private val clientId: String,
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    private val objectMapper = jacksonObjectMapper()

    fun start(): DeviceAuthorization {
        val request =
            Request
                .Builder()
                .url("$serverUrl/realms/$realm/protocol/openid-connect/auth/device")
                .post(FormBody.Builder().add("client_id", clientId).build())
                .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DeviceFlowException("device authorization failed (HTTP ${response.code}): $body")
            }
            return objectMapper.readValue(body)
        }
    }

    /**
     * Polls the token endpoint until the user approves the login, honoring the server-provided
     * poll interval and RFC 8628 `slow_down` responses. Throws a [DeviceFlowException] when the
     * request expires or the user denies it.
     */
    fun awaitTokens(authorization: DeviceAuthorization): DeviceTokens {
        var intervalSeconds = authorization.intervalSeconds.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + authorization.expiresInSeconds * 1000

        val request =
            Request
                .Builder()
                .url("$serverUrl/realms/$realm/protocol/openid-connect/token")
                .post(
                    FormBody
                        .Builder()
                        .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                        .add("device_code", authorization.deviceCode)
                        .add("client_id", clientId)
                        .build(),
                ).build()

        while (System.currentTimeMillis() < deadline) {
            sleep(intervalSeconds * 1000)

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return objectMapper.readValue(body)
                }

                val error = runCatching { objectMapper.readValue<TokenError>(body) }.getOrNull()
                when (error?.error) {
                    "authorization_pending" -> Unit
                    "slow_down" -> intervalSeconds += 5
                    "expired_token" -> throw DeviceFlowException("the login request expired, run login again")
                    "access_denied" -> throw DeviceFlowException("the login was denied")
                    else -> throw DeviceFlowException("token request failed (HTTP ${response.code}): $body")
                }
            }
        }

        throw DeviceFlowException("the login request expired, run login again")
    }

    /** Revokes a refresh token so logout invalidates the session instead of just forgetting it. */
    fun revoke(refreshToken: String) {
        val request =
            Request
                .Builder()
                .url("$serverUrl/realms/$realm/protocol/openid-connect/revoke")
                .post(
                    FormBody
                        .Builder()
                        .add("client_id", clientId)
                        .add("token", refreshToken)
                        .add("token_type_hint", "refresh_token")
                        .build(),
                ).build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DeviceFlowException("token revocation failed (HTTP ${response.code})")
            }
        }
    }
}

/** Best-effort display name from the access token's payload claims; null when not parsable. */
fun userDisplayName(accessToken: String): String? =
    runCatching {
        val payload = Base64.getUrlDecoder().decode(accessToken.split(".")[1]).decodeToString()
        val claims = jacksonObjectMapper().readTree(payload)
        claims.get("preferred_username")?.asText() ?: claims.get("email")?.asText()
    }.getOrNull()
