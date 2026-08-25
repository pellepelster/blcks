package de.solidblocks.cloud.model.environments

import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class EnvironmentsRepositoryTest
    @Autowired
    constructor(
        private val repository: EnvironmentsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val dsl: DSLContext,
    ) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment =
                repository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unknown
                it.status.status shouldBe EnvironmentStatus.unknown
            }

            entityHealthRepository.updateStatus(environment.id, HealthStatus.healthy)
            entityStatusRepository.updateStatus(environment.id, EnvironmentStatus.pending)

            repository.get(environment.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.healthy
                it.status.status shouldBe EnvironmentStatus.pending
            }
        }

        @Test
        fun `create rejects a name that could forge an srn permission`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "*", false, adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create(tenant.id, "a:b", false, adminPermissions())
            }
        }

        @Test
        fun `create stores an environment`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")

            val created =
                repository.create(
                    tenant = tenant.id,
                    name = name,
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            created.name shouldBe EnvironmentName(name)
            created.tenant.id shouldBe tenant.id

            repository.get(tenant.id, EnvironmentName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `creating a public default environment unsets the previous default for the tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val first = createEnvironment(tenant.id, publicDefault = true)
            repository.get(first.id, adminPermissions())?.publicDefault shouldBe true

            val second = createEnvironment(tenant.id, publicDefault = true)

            repository.get(first.id, adminPermissions())?.publicDefault shouldBe false
            repository.get(second.id, adminPermissions())?.publicDefault shouldBe true
            repository.list(adminPermissions()).any { it.publicDefault } shouldBe true
        }

        @Test
        fun `create assigns every environment its own logs project`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val first = repository.create(tenant.id, randomName("environment"), false, adminPermissions())
            val second = repository.create(tenant.id, randomName("environment"), false, adminPermissions())

            first.logsProjectId.value shouldBeGreaterThanOrEqual 1
            second.logsProjectId.value shouldBeGreaterThan first.logsProjectId.value
            // the reference carries both halves of the log store's tenant
            first.toReference().logsProjectId shouldBe first.logsProjectId
            first.toReference().tenant.logsAccountId shouldBe tenant.logsAccountId
        }

        // 0 is the root tenant of the log store, which no environment may ever be given
        @Test
        fun `the schema rejects the root logs project`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment = repository.create(tenant.id, randomName("environment"), false, adminPermissions())

            shouldThrow<DataAccessException> {
                dsl
                    .update(ENVIRONMENTS)
                    .set(ENVIRONMENTS.LOGS_PROJECT_ID, 0L)
                    .where(ENVIRONMENTS.ID.eq(environment.id.uuid))
                    .execute()
            }
        }

        @Test
        fun `the schema rejects a second public default environment per tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            createEnvironment(tenant.id, publicDefault = true)
            val second = createEnvironment(tenant.id, publicDefault = false)

            shouldThrow<DataAccessException> {
                dsl
                    .update(ENVIRONMENTS)
                    .set(ENVIRONMENTS.PUBLIC_DEFAULT, true)
                    .where(ENVIRONMENTS.ID.eq(second.id.uuid))
                    .execute()
            }
        }

        @Test
        fun `get by resource id reflects persisted state`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            repository.list(adminPermissions()).any { it.publicDefault } shouldBe false

            val environment = createEnvironment(tenant.id, publicDefault = true)

            repository.list(adminPermissions()).any { it.publicDefault } shouldBe true
            repository.get(environment.resourceId, adminPermissions())?.id shouldBe environment.id
        }

        @Test
        fun `get by name is ambiguous across tenants and must be scoped`(modelTestbed: ModelTestbed) {
            val tenantA = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val tenantB = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val sharedName = "shared-env"
            val environmentA =
                repository.create(
                    tenant = tenantA.id,
                    name = sharedName,
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = tenantB.id,
                name = sharedName,
                publicDefault = false,
                permissions = adminPermissions(),
            )

            shouldThrow<IllegalStateException> {
                repository.get(EnvironmentName(sharedName), adminPermissions())
            }
            repository.get(tenantA.id, EnvironmentName(sharedName), adminPermissions())?.id shouldBe environmentA.id
        }

        @Test
        fun `empty permissions grant no visibility`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment = createEnvironment(tenant.id, publicDefault = false)

            repository.list(tenant.id, ResourcePermissions()) shouldHaveSize 0
            repository.get(environment.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's environments`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            createEnvironment(acme.id, publicDefault = false)
            createEnvironment(globex.id, publicDefault = false)

            repository.list("srn:*:acme:*:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `an environment scoped permission does not leak the same name from another tenant`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            val acmeProd =
                repository.create(
                    tenant = acme.id,
                    name = "prod",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            repository.create(
                tenant = globex.id,
                name = "prod",
                publicDefault = false,
                permissions = adminPermissions(),
            )

            repository.list("srn:*:acme:*:prod:*".parsePermissions()).map { it.id } shouldBe listOf(acmeProd.id)
        }

        @Test
        fun `a wildcard permission combined with a narrower one still grants everything`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            createEnvironment(acme.id, publicDefault = false)
            createEnvironment(globex.id, publicDefault = false)

            // The wildcard grant must not be swallowed when OR-combined with the tenant-scoped one.
            repository.list(listOf("srn:*:acme:*:*:*", "srn:*:*:*:*:*").parsePermissions()) shouldHaveSize 2
        }

        private fun createEnvironment(
            tenant: TenantId,
            publicDefault: Boolean,
        ) = repository.create(
            tenant = tenant,
            name = randomName("environment"),
            publicDefault = publicDefault,
            permissions = adminPermissions(),
        )
    }
