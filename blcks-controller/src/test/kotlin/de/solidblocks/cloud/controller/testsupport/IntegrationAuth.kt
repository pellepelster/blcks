package de.solidblocks.cloud.controller.testsupport

import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.Date
import java.util.UUID

/**
 * Signed tokens for tests that go over real HTTP, without a keycloak.
 *
 * The application's own [de.solidblocks.cloud.backend.security.SecurityConfig] decoder is left
 * exactly as it runs in production - signature, issuer and audience are all still checked. Only
 * the source of the keys changes: this serves a JWK set from a local http server and the test
 * points `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` at it, so a token signed here
 * validates the same way a keycloak-issued one does.
 *
 * Issuer and audience have to match the `KeycloakProperties` bean the test context supplies (see
 * `BackendServiceTestConfiguration`), which is why they are derived from the same values rather
 * than hard-coded next to it.
 */
object IntegrationAuth {
    /** Matches `application-local.yml`, so admin calls use the token the local stack uses. */
    const val ADMIN_TOKEN = "aaaa-bbbb-cccc"

    private const val KEY_ID = "integration-test-key"

    private val key: RSAKey =
        RSAKeyGenerator(2048)
            .keyID(KEY_ID)
            .generate()

    private val signer = RSASSASigner(key)

    private val server: HttpServer by lazy {
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/jwks") { exchange ->
                val body = JWKSet(key.toPublicJWK()).toString().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            // a daemon executor so a forgotten shutdown cannot keep the test jvm alive
            executor = null
            start()
        }
    }

    /** Started on first use and shared by every test in the jvm; there is nothing to tear down. */
    fun jwkSetUri(): String = "http://127.0.0.1:${server.address.port}/jwks"

    /**
     * A token the converter will resolve to [tenantName]. [subject] has to be the `sub` the user
     * was provisioned with - the converter looks the user up by it and checks that it belongs to
     * the tenant the groups name, so a mismatch is a 401 rather than a wrong-tenant request.
     */
    fun tenantToken(
        subject: String,
        tenantName: String,
        issuer: String,
        clientId: String,
        email: String = "actor@blcks.local",
        expiresAt: Instant = Instant.now().plusSeconds(300),
    ): String {
        val claims =
            JWTClaimsSet
                .Builder()
                .subject(subject)
                .issuer(issuer)
                .claim("azp", clientId)
                .claim("email", email)
                .claim("groups", listOf("/$tenantName"))
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(expiresAt))
                .build()

        val header =
            JWSHeader
                .Builder(JWSAlgorithm.RS256)
                .type(JOSEObjectType.JWT)
                .keyID(KEY_ID)
                .build()

        return SignedJWT(header, claims).apply { sign(signer) }.serialize()
    }
}
