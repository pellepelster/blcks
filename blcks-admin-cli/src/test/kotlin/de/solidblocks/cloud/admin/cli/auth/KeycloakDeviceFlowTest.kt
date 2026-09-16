package de.solidblocks.cloud.admin.cli.auth

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Test

class KeycloakDeviceFlowTest {
    private val authorizationBody =
        """
        {
          "device_code": "the-device-code",
          "user_code": "ABCD-EFGH",
          "verification_uri": "http://keycloak/device",
          "verification_uri_complete": "http://keycloak/device?user_code=ABCD-EFGH",
          "expires_in": 600,
          "interval": 5
        }
        """.trimIndent()

    private val tokensBody = """{"access_token": "the-access-token", "refresh_token": "the-refresh-token"}"""

    private fun MockWebServer.flow(sleeps: MutableList<Long> = mutableListOf()) =
        KeycloakDeviceFlow(
            serverUrl = url("/").toString().trimEnd('/'),
            realm = "blcks",
            clientId = "blcks-cli",
            sleep = { sleeps.add(it) },
        )

    @Test
    fun `start requests a device authorization for the client`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(authorizationBody))

            val authorization = server.flow().start()

            authorization.deviceCode shouldBe "the-device-code"
            authorization.userCode shouldBe "ABCD-EFGH"
            authorization.verificationUriComplete shouldBe "http://keycloak/device?user_code=ABCD-EFGH"
            authorization.intervalSeconds shouldBe 5

            val request = server.takeRequest()
            request.path shouldBe "/realms/blcks/protocol/openid-connect/auth/device"
            // an offline session, so the sign-in outlives the browser's
            request.body.readUtf8() shouldBe "client_id=blcks-cli&scope=openid%20offline_access"
        }
    }

    @Test
    fun `awaitTokens polls until the login is approved`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(authorizationBody))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "authorization_pending"}"""))
            server.enqueue(MockResponse().setBody(tokensBody))

            val flow = server.flow()
            val tokens = flow.awaitTokens(flow.start())

            tokens.accessToken shouldBe "the-access-token"
            tokens.refreshToken shouldBe "the-refresh-token"

            server.takeRequest()
            val poll = server.takeRequest()
            poll.path shouldBe "/realms/blcks/protocol/openid-connect/token"
            val pollBody = poll.body.readUtf8()
            pollBody shouldContain "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"
            pollBody shouldContain "device_code=the-device-code"
            server.requestCount shouldBe 3
        }
    }

    @Test
    fun `awaitTokens honors slow_down by increasing the poll interval`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(authorizationBody))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "slow_down"}"""))
            server.enqueue(MockResponse().setBody(tokensBody))

            val sleeps = mutableListOf<Long>()
            val flow = server.flow(sleeps)
            flow.awaitTokens(flow.start())

            sleeps shouldBe listOf(5000L, 10000L)
        }
    }

    @Test
    fun `awaitTokens fails when the login is denied`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(authorizationBody))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "access_denied"}"""))

            val flow = server.flow()
            val authorization = flow.start()

            shouldThrow<DeviceFlowException> { flow.awaitTokens(authorization) }.message shouldBe "the login was denied"
        }
    }

    @Test
    fun `awaitTokens fails when the request expires on the server`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(authorizationBody))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "expired_token"}"""))

            val flow = server.flow()
            val authorization = flow.start()

            shouldThrow<DeviceFlowException> { flow.awaitTokens(authorization) }
                .message shouldBe "the login request expired, run login again"
        }
    }

    @Test
    fun `revoke posts the refresh token to the revocation endpoint`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse())

            server.flow().revoke("the-refresh-token")

            val request = server.takeRequest()
            request.path shouldBe "/realms/blcks/protocol/openid-connect/revoke"
            request.body.readUtf8() shouldBe "client_id=blcks-cli&token=the-refresh-token&token_type_hint=refresh_token"
        }
    }

    @Test
    fun `userDisplayName extracts the username from the token payload`() {
        val payload =
            java.util.Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString("""{"preferred_username":"pelle"}""".toByteArray())

        userDisplayName("header.$payload.signature") shouldBe "pelle"
        userDisplayName("not-a-jwt") shouldBe null
    }
}
