package de.solidblocks.victorialogs

import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.TenantResourceId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.temporal.ChronoUnit
import java.util.Base64

class LogsTokenMinterTest {
    private val tenant = LogsTenant(42, 7)

    /** A key the way terraform hands it over: PKCS#8, P-256. */
    private fun pkcs8Pem(): String {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(generator.generateKeyPair().private.encoded)
        return "-----BEGIN PRIVATE KEY-----\n$encoded\n-----END PRIVATE KEY-----\n"
    }

    @Test
    fun `a token names the server, the write scope and the tenant`() {
        val minter = LogsTokenMinter(pkcs8Pem())

        val token = minter.mint(ServerResourceId("srv1"), tenant, TenantResourceId("tnt1"))

        val claims = SignedJWT.parse(token).jwtClaimsSet
        claims.issuer shouldBe LogsTokenMinter.ISSUER
        claims.subject shouldBe "srv1"
        claims.getStringClaim("scope") shouldBe "logs:write"
        claims.getJSONObjectClaim("vm_access")["logs_account_id"] shouldBe 42L
        claims.getJSONObjectClaim("vm_access")["logs_project_id"] shouldBe 7L
        // vmauth rejects a token without an expiry, so it is as far out as the environment's
        // certificate authorities live
        claims.expirationTime.toInstant() shouldBe claims.issueTime.toInstant().plus(3650, ChronoUnit.DAYS)
        SignedJWT
            .parse(token)
            .header.algorithm.name shouldBe "ES256"
    }

    /**
     * The metric store has no tenants of its own, so the tenant travels as the label vmauth
     * enforces on every series the machine writes - see the write route in the local auth.yml.
     */
    @Test
    fun `a token carries the label the metric store separates tenants by`() {
        val minter = LogsTokenMinter(pkcs8Pem())

        val token = minter.mint(ServerResourceId("srv1"), tenant, TenantResourceId("tnt1"))

        SignedJWT.parse(token).jwtClaimsSet.getJSONObjectClaim("vm_access")["metrics_extra_labels"] shouldBe
            listOf("tenant_resource_id=tnt1")
    }

    @Test
    fun `a token verifies against the public half of the configured key and no other`() {
        val minter = LogsTokenMinter(pkcs8Pem())
        val token = minter.mint(ServerResourceId("srv1"), tenant, TenantResourceId("tnt1"))

        minter.verifies(token) shouldBe true
        LogsTokenMinter(pkcs8Pem()).verifies(token) shouldBe false
        minter.publicKeyPem shouldContain "BEGIN PUBLIC KEY"
    }

    @Test
    fun `without a key an ephemeral one signs`() {
        val minter = LogsTokenMinter(null)

        minter.verifies(minter.mint(ServerResourceId("srv1"), tenant, TenantResourceId("tnt1"))) shouldBe true
    }

    @Test
    fun `the root tenant is never minted`() {
        shouldThrow<IllegalArgumentException> {
            LogsTokenMinter(
                null,
            ).mint(ServerResourceId("srv1"), LogsTenant.ROOT, TenantResourceId("tnt1"))
        }
    }
}
