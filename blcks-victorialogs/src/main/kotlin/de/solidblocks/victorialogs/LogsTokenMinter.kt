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
                        METRICS_EXTRA_LABELS_CLAIM to listOf("$TENANT_LABEL=${tenantResourceId.id}"),
                    ),
                ).build()

        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).build(), claims)
            .apply { sign(signer) }
            .serialize()
    }

    fun verifies(token: String): Boolean = SignedJWT.parse(token).verify(ECDSAVerifier(key.toECPublicKey()))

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

        const val VALIDITY_DAYS = 10L * 365

        const val SCOPE_CLAIM = "scope"

        const val WRITE_SCOPE = "logs:write"

        const val VM_ACCESS_CLAIM = "vm_access"

        const val ACCOUNT_ID_CLAIM = "logs_account_id"

        const val PROJECT_ID_CLAIM = "logs_project_id"

        const val METRICS_EXTRA_LABELS_CLAIM = "metrics_extra_labels"

        const val TENANT_LABEL = "tenant_resource_id"

        private const val CURVE = "secp256r1"
    }
}
