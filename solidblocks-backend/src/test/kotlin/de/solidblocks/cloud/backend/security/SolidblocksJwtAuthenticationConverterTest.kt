package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import java.time.Instant
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class SolidblocksJwtAuthenticationConverterTest
    @Autowired
    constructor(
        private val converter: SolidblocksJwtAuthenticationConverter,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
    ) {
        private fun jwt(groups: List<String>) =
            Jwt
                .withTokenValue("token")
                .header("alg", "none")
                .subject("sub")
                .claim("email", "user@example.com")
                .claim("groups", groups)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build()

        @Test
        fun `resolves the principal's tenant id from the group`() {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantsService.getByName(TenantName(name), adminPermissions())!!

            val principal = converter.convert(jwt(listOf("/$name"))).principal as SolidblocksJwtPrincipal

            principal.tenant shouldBe tenant.id
            principal.tenantName shouldBe TenantName(name)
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
    }
