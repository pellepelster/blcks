package de.solidblocks.backend.security

import de.solidblocks.backend.BackendModelTestConfiguration
import de.solidblocks.backend.environment.EnvironmentService
import de.solidblocks.backend.register.TenantProvisioner
import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.backend.service.DockerService
import de.solidblocks.backend.service.PostgresService
import de.solidblocks.backend.service.ServiceManagerRegistry
import de.solidblocks.backend.service.ServicesService
import de.solidblocks.backend.tenant.TenantService
import de.solidblocks.backend.user.UserService
import de.solidblocks.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.model.db.tables.references.SERVICES
import de.solidblocks.model.db.tables.references.TENANTS
import de.solidblocks.model.db.tables.references.USERS
import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import java.time.Instant
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        UserService::class,
        TenantService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ServicesService::class,
        ServiceManagerRegistry::class,
        DockerService::class,
        PostgresService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
class SolidblocksJwtAuthenticationConverterTest
    @Autowired
    constructor(
        private val converter: SolidblocksJwtAuthenticationConverter,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(USERS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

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
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!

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
