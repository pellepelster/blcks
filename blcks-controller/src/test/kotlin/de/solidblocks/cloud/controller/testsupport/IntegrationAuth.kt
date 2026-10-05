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

object IntegrationAuth {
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
            executor = null
            start()
        }
    }

    fun jwkSetUri(): String = "http://127.0.0.1:${server.address.port}/jwks"

    fun tenantToken(
        subject: String,
        tenantName: String,
        issuer: String,
        clientId: String,
        email: String = "actor@blcks.local",
        expiresAt: Instant = Instant.now().plusSeconds(300),
        type: String? = "Bearer",
    ): String {
        val claims =
            JWTClaimsSet
                .Builder()
                .apply { type?.let { claim("typ", it) } }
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
