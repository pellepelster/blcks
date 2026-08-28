package de.solidblocks.victorialogs

import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.ECDSASigner
import com.nimbusds.jose.crypto.ECDSAVerifier
import com.nimbusds.jose.jwk.Curve
import com.nimbusds.jose.jwk.ECKey
import com.nimbusds.jose.jwk.gen.ECKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.TenantResourceId
import org.bouncycastle.jce.ECNamedCurveTable
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jce.spec.ECPublicKeySpec
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date

/**
 * Mints the tokens a service machine ships its journal and its host metrics with: one per server,
 * ES256, scoped to writing into the tenant of the token and nothing else. vmauth verifies the signature with the
 * public half and files every record under the tenant the `vm_access` claim names, whatever the
 * machine put in its own headers.
 *
 * The expiry is [VALIDITY_DAYS] out, which is as close to none as vmauth allows: it rejects a
 * token that carries no `exp` at all. A machine gets a fresh one on every deployment, and the
 * whole set is revoked by replacing the key - vmauth has no revocation of its own.
 *
 * The key is a PKCS#8 private key on the P-256 curve, the one the environment's terraform hands
 * both the controller and the log store, as a pem or as its base64 body on one line - which is
 * how it arrives from an environment, where it travels through a systemd unit file. The local
 * stack keeps its own pair, checked in on both sides. Without a key at all an ephemeral one is
 * generated and the tokens only look right: vmauth verifies none of them, and every record a
 * machine ships is refused.
 */
class LogsTokenMinter(
    privateKeyPem: String?,
) {
    private val key: ECKey =
        if (privateKeyPem.isNullOrBlank()) {
            ECKeyGenerator(Curve.P_256).generate()
        } else {
            parse(privateKeyPem)
        }

    private val signer = ECDSASigner(key)

    /** The public half, as vmauth takes it in `public_keys`. */
    val publicKeyPem: String =
        "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.toECPublicKey().encoded) +
            "\n-----END PUBLIC KEY-----\n"

    fun mint(
        serverResourceId: ServerResourceId,
        tenant: LogsTenant,
        tenantResourceId: TenantResourceId,
        issuedAt: Instant = Instant.now(),
    ): String {
        require(tenant != LogsTenant.ROOT) { "a machine token must not name the root tenant" }

        val claims =
            JWTClaimsSet
                .Builder()
                .issuer(ISSUER)
                .subject(serverResourceId.id)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(VALIDITY_DAYS, ChronoUnit.DAYS)))
                .claim(SCOPE_CLAIM, WRITE_SCOPE)
                .claim(
                    VM_ACCESS_CLAIM,
                    mapOf(
                        ACCOUNT_ID_CLAIM to tenant.accountId,
                        PROJECT_ID_CLAIM to tenant.projectId,
                        // What the metric store separates tenants by: it has no tenants of its own,
                        // so vmauth turns this into the `extra_label` it applies to every series the
                        // machine writes, overwriting the label the machine put there itself.
                        METRICS_EXTRA_LABELS_CLAIM to listOf("$TENANT_LABEL=${tenantResourceId.id}"),
                    ),
                ).build()

        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).build(), claims)
            .apply { sign(signer) }
            .serialize()
    }

    /** Whether [token] was signed with this key - what vmauth checks - for the tests that mint. */
    fun verifies(token: String): Boolean = SignedJWT.parse(token).verify(ECDSAVerifier(key.toECPublicKey()))

    /**
     * A PKCS#8 pem carries the curve and the private scalar, and the public point is the scalar
     * times the curve's generator - derived here, so the controller needs the one file only.
     */
    private fun parse(pem: String): ECKey {
        val der =
            pem
                .lines()
                .filterNot { it.startsWith("-----") }
                .joinToString("")
                .trim()
                .let { Base64.getDecoder().decode(it) }
        val privateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der)) as ECPrivateKey

        val curve = ECNamedCurveTable.getParameterSpec(CURVE)
        val publicKey =
            KeyFactory
                .getInstance("EC", BouncyCastleProvider())
                .generatePublic(ECPublicKeySpec(curve.g.multiply(privateKey.s), curve)) as ECPublicKey

        return ECKey.Builder(Curve.P_256, publicKey).privateKey(privateKey).build()
    }

    companion object {
        const val ISSUER = "blcks-controller"

        /** As long as the environment's certificate authorities live; see the class comment. */
        const val VALIDITY_DAYS = 10L * 365

        const val SCOPE_CLAIM = "scope"

        const val WRITE_SCOPE = "logs:write"

        const val VM_ACCESS_CLAIM = "vm_access"

        const val ACCOUNT_ID_CLAIM = "logs_account_id"

        const val PROJECT_ID_CLAIM = "logs_project_id"

        /** vmauth renders this one as `{{.MetricsExtraLabels}}`; the entries are `label=value`. */
        const val METRICS_EXTRA_LABELS_CLAIM = "metrics_extra_labels"

        /** The label every series of a tenant carries, and the one vmauth enforces. */
        const val TENANT_LABEL = "tenant_resource_id"

        private const val CURVE = "secp256r1"
    }
}
