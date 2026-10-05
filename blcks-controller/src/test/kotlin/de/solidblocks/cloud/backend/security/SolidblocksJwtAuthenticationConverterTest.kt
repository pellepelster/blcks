package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.user.PrincipalTenantCache
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.provisionTenant
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import java.util.UUID

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        SolidblocksJwtAuthenticationConverter::class,
        PrincipalTenantCache::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class SolidblocksJwtAuthenticationConverterTest
    @Autowired
    constructor(
        private val converter: SolidblocksJwtAuthenticationConverter,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun jwt(
            groups: List<String>,
            subject: String = "sub",
        ) = Jwt
            .withTokenValue("token")
            .header("alg", "none")
            .subject(subject)
            .claim("email", "user@example.com")
            .claim("groups", groups)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build()

        @Test
        fun `resolves the principal's tenant id from the group`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)

            val principal =
                converter.convert(jwt(listOf("/${tenant.name.name}"), subject)).principal as SolidblocksJwtPrincipal

            principal.tenant shouldBe tenant.id
            principal.tenantName shouldBe tenant.name
        }

        @Test
        fun `rejects a token whose tenant does not exist`() {
            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/does-not-exist")))
            }
        }

        @Test
        fun `rejects a token with ambiguous group membership`() {
            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/acme", "/globex")))
            }
        }

        @Test
        fun `rejects a token for a subject this side has never seen`() {
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = UUID.randomUUID().toString())

            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/${tenant.name.name}"), UUID.randomUUID().toString()))
            }
        }

        @Test
        fun `rejects a token naming a tenant its user does not belong to`() {
            val subject = UUID.randomUUID().toString()
            provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val other = provisionTenant(tenantProvisioner, tenantService, subject = UUID.randomUUID().toString())

            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/${other.name.name}"), subject))
            }
        }

        @Test
        fun `a denial names no subject`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = UUID.randomUUID().toString())

            val exception =
                shouldThrow<InvalidBearerTokenException> {
                    converter.convert(jwt(listOf("/${tenant.name.name}"), subject))
                }

            exception.message shouldNotContain subject
            exception.error.description shouldNotContain subject
        }

        @Test
        fun `every denial gives the same answer`() {
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = UUID.randomUUID().toString())

            val unknownTenant = shouldThrow<InvalidBearerTokenException> { converter.convert(jwt(listOf("/does-not-exist"))) }
            val unknownUser =
                shouldThrow<InvalidBearerTokenException> {
                    converter.convert(jwt(listOf("/${tenant.name.name}"), UUID.randomUUID().toString()))
                }
            val ambiguous = shouldThrow<InvalidBearerTokenException> { converter.convert(jwt(listOf("/acme", "/globex"))) }

            unknownTenant.message shouldBe SolidblocksJwtAuthenticationConverter.DENIED
            unknownUser.message shouldBe SolidblocksJwtAuthenticationConverter.DENIED
            ambiguous.message shouldBe SolidblocksJwtAuthenticationConverter.DENIED
        }
    }
