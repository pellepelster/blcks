package de.solidblocks.cloud.model.environments

import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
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
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import org.springframework.test.context.TestPropertySource

/**
 * The limit is pinned low rather than read from the fixtures' raised numbers
 * (`model-test.properties`): a test of the limit has to reach it, and reaching a hundred would
 * be a hundred creates. The tests below count in [SolidblocksLimitsConfiguration] all the same,
 * so the number here is the only place it is written.
 */
@SpringBootTest(classes = [ModelTestConfiguration::class])
@TestPropertySource(properties = ["solidblocks.limits.environments-per-tenant=3"])
@ExtendWith(ModelTestbedExtension::class)
class EnvironmentsRepositoryTest
    @Autowired
    constructor(
        private val repository: EnvironmentsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val limits: SolidblocksLimitsConfiguration,
        private val dsl: DSLContext,
    ) {
        /** An environment goes last: everything it holds has to be deleted before it can be. */
        @Test
        fun `requestDeletion refuses while the environment still holds a server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.HasServers
            repository.activeServerNames(fixture.environment.id) shouldBe listOf(fixture.server.name.name)
            repository
                .get(fixture.environment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldBeNull()

            // a server that is itself deleted is no longer one of the environment's machines
            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions())
            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.Requested
        }

        /**
         * A deployed service is checked for as well, and named on its own. The pair is left
         * unplaced, so the deployment occupies no machine and the environment's own server can be
         * deleted first - which is what leaves the deployment as the only thing to refuse on.
         */
        @Test
        fun `requestDeletion refuses while a service is deployed into the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )
            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions())
            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.HasDeployments
            repository.deployedServiceNames(fixture.environment.id) shouldBe listOf(fixture.service.name.name)

            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.Requested
        }

        /**
         * The order the three come off in: a deployment, then the machine it ran on, then the
         * environment. Each refusal names the next thing to go.
         */
        @Test
        fun `a deployment, its server and its environment are deleted in that order`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.HasServers
            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions()) shouldBe
                de.solidblocks.cloud.model.servers.ServerDeletionResult.HasDeployments

            // the undeploy asks for the machine it leaves behind, so the order holds itself
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            modelTestbed.deploymentsRepository.markDeleted(deployment.id).servers shouldBe listOf(fixture.server.id)

            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions()) shouldBe
                de.solidblocks.cloud.model.servers.ServerDeletionResult.AlreadyRequested
            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            repository.requestDeletion(fixture.environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.Requested
        }

        @Test
        fun `requestDeletion records the request, and markDeleted closes it once`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment

            // nobody asked: a destroy firing on an environment not being deleted marks nothing
            repository.markDeleted(environment.id) shouldBe false

            repository.requestDeletion(environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.Requested
            val requested = repository.get(environment.id, adminPermissions()).shouldNotBeNull()
            requested.deletionRequested.shouldNotBeNull()
            requested.deleted.shouldBeNull()
            requested.isActive shouldBe true
            // asking again is not an error; the request stands
            repository.requestDeletion(environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.AlreadyRequested

            repository.markDeleted(environment.id) shouldBe true
            val deleted = repository.get(environment.id, adminPermissions()).shouldNotBeNull()
            deleted.deleted.shouldNotBeNull()
            deleted.isActive shouldBe false
            repository.requestDeletion(environment.id, adminPermissions()) shouldBe EnvironmentDeletionResult.NotActive

            // a second run of the destroy after the first went through moves nothing
            repository.markDeleted(environment.id) shouldBe false
            repository.get(environment.id, adminPermissions()).shouldNotBeNull().deleted shouldBe deleted.deleted
        }

        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val environment =
                repository
                    .create(
                        tenant = tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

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
                repository
                    .create(
                        tenant = tenant.id,
                        name = name,
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            created.name shouldBe EnvironmentName(name)
            created.tenant.id shouldBe tenant.id

            repository.get(tenant.id, EnvironmentName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create refuses a name another environment of the tenant holds`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")

            repository.create(tenant.id, name, false, adminPermissions()).created()

            // the same answer a create gets that read the name as free a moment earlier: the count
            // and the name are read under a lock on the tenant, so the second cannot overtake
            repository.create(tenant.id, name, false, adminPermissions()) shouldBe EnvironmentCreationResult.NameTaken

            repository.list(tenant.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `create refuses once the tenant holds as many environments as it may`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            repeat(limits.environmentsPerTenant) {
                repository.create(tenant.id, randomName("environment"), false, adminPermissions()).created()
            }

            repository.create(tenant.id, randomName("environment"), false, adminPermissions()) shouldBe
                EnvironmentCreationResult.LimitReached

            repository.list(tenant.id, adminPermissions()) shouldHaveSize limits.environmentsPerTenant
        }

        @Test
        fun `a deleted environment gives back its name and its slot`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val name = randomName("environment")

            val first = repository.create(tenant.id, name, false, adminPermissions()).created()
            repeat(limits.environmentsPerTenant - 1) {
                repository.create(tenant.id, randomName("environment"), false, adminPermissions()).created()
            }
            repository.create(tenant.id, name, false, adminPermissions()) shouldBe EnvironmentCreationResult.LimitReached

            // asked for, but not through: it holds its bucket and its network until the destroy is
            // done, so it holds its name and its slot too
            repository.requestDeletion(first.id, adminPermissions()) shouldBe EnvironmentDeletionResult.Requested
            repository.create(tenant.id, name, false, adminPermissions()) shouldBe EnvironmentCreationResult.LimitReached

            repository.markDeleted(first.id) shouldBe true

            val second = repository.create(tenant.id, name, false, adminPermissions()).created()
            second.id shouldNotBe first.id
            second.name shouldBe EnvironmentName(name)

            // the name reaches the environment that holds it now, not both that carry it
            repository.get(tenant.id, EnvironmentName(name), adminPermissions())?.id shouldBe second.id
            repository.get(EnvironmentName(name), adminPermissions())?.id shouldBe second.id

            // and the deleted one is out of the list, but still reachable by id for its destroy
            repository.list(tenant.id, adminPermissions()) shouldHaveSize limits.environmentsPerTenant
            repository
                .get(first.id, adminPermissions())
                .shouldNotBeNull()
                .deleted
                .shouldNotBeNull()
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
            val first = repository.create(tenant.id, randomName("environment"), false, adminPermissions()).created()
            val second = repository.create(tenant.id, randomName("environment"), false, adminPermissions()).created()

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
            val environment = repository.create(tenant.id, randomName("environment"), false, adminPermissions()).created()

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
                repository
                    .create(
                        tenant = tenantA.id,
                        name = sharedName,
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            repository
                .create(
                    tenant = tenantB.id,
                    name = sharedName,
                    publicDefault = false,
                    permissions = adminPermissions(),
                ).created()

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
                repository
                    .create(
                        tenant = acme.id,
                        name = "prod",
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            repository
                .create(
                    tenant = globex.id,
                    name = "prod",
                    publicDefault = false,
                    permissions = adminPermissions(),
                ).created()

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
        ) = repository
            .create(
                tenant = tenant,
                name = randomName("environment"),
                publicDefault = publicDefault,
                permissions = adminPermissions(),
            ).created()
    }
