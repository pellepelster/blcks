package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class TenantsRepositoryTest
    @Autowired
    constructor(
        private val repository: TenantsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
    ) {
        @Test
        fun `create persists a tenant retrievable by id and by name`() {
            val name = randomName("tenant")

            val created = repository.create(name, adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe TenantName(name)
            created.resourceId.id.length shouldBe 12

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(TenantName(name), adminPermissions())?.id shouldBe created.id
        }

        // the log store's account, which a resource id cannot stand in for: never 0, the
        // root tenant the platform's own writers use, and never the same for two tenants
        @Test
        fun `create assigns every tenant its own logs account`() {
            val first = repository.create(randomName("tenant"), adminPermissions())
            val second = repository.create(randomName("tenant"), adminPermissions())

            first.logsAccountId.value shouldBeGreaterThanOrEqual 1
            second.logsAccountId.value shouldBeGreaterThan first.logsAccountId.value
            first.toReference().logsAccountId shouldBe first.logsAccountId
            repository.get(first.id, adminPermissions())?.logsAccountId shouldBe first.logsAccountId
        }

        @Test
        fun `create rejects a name that could forge an srn permission`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("*", adminPermissions())
            }
            shouldThrow<IllegalArgumentException> {
                repository.create("acme:globex", adminPermissions())
            }
        }

        @Test
        fun `list returns all tenants`() {
            repository.create(randomName("tenant"), adminPermissions())
            repository.create(randomName("tenant"), adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `get by name reflects whether a tenant of that name is present`() {
            val name = randomName("tenant")

            (repository.get(TenantName(name), adminPermissions()) != null) shouldBe false
            repository.create(name, adminPermissions())
            (repository.get(TenantName(name), adminPermissions()) != null) shouldBe true
        }

        @Test
        fun `tenant scoped permissions only match the named tenant`() {
            val acme = repository.create("acme", adminPermissions())
            repository.create("globex", adminPermissions())

            val permissions = "srn:*:acme:*:*:*".parsePermissions()

            repository.list(permissions) shouldHaveSize 1
            repository.get(acme.id, permissions).shouldNotBeNull()
            repository.get(TenantName("globex"), permissions).shouldBeNull()
        }

        @Test
        fun `empty permissions grant no visibility`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(tenant.id, ResourcePermissions()).shouldBeNull()
            repository.get(tenant.name, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `list returns the latest health for each tenant via the join`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())
            entityHealthRepository.updateStatus(tenant.id, HealthStatus.unhealthy)
            entityHealthRepository.updateStatus(tenant.id, HealthStatus.healthy)

            val loaded = repository.list(adminPermissions()).single { it.id == tenant.id }

            loaded.health.status shouldBe HealthStatus.healthy
        }

        @Test
        fun `list defaults to unknown health when a tenant has no health row`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            val loaded = repository.list(adminPermissions()).single { it.id == tenant.id }

            loaded.health.status shouldBe HealthStatus.unknown
        }

        @Test
        fun `the tenant carries breadcrumbs for its resource groups and environments`(modelTestbed: ModelTestbed) {
            val tenant = repository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val environment =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            val loaded = repository.get(tenant.id, adminPermissions())!!

            loaded.resourceGroups shouldHaveSize 1
            loaded.resourceGroups.single().id shouldBe resourceGroup.id
            loaded.environments shouldHaveSize 1
            loaded.environments.single().id shouldBe environment.id
        }

        @Test
        fun `list partitions breadcrumbs per tenant`(modelTestbed: ModelTestbed) {
            val tenantA = repository.create(randomName("tenant"), adminPermissions())
            val tenantB = repository.create(randomName("tenant"), adminPermissions())
            val resourceGroupA =
                modelTestbed.resourceGroupsRepository.create(tenantA.id, randomName("resource-group"), adminPermissions())
            val resourceGroupB =
                modelTestbed.resourceGroupsRepository.create(tenantB.id, randomName("resource-group"), adminPermissions())
            val environmentB =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = tenantB.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            val loaded = repository.list(adminPermissions()).associateBy { it.id }

            loaded.getValue(tenantA.id).resourceGroups.map { it.id } shouldBe listOf(resourceGroupA.id)
            loaded.getValue(tenantA.id).environments shouldHaveSize 0
            loaded.getValue(tenantB.id).resourceGroups.map { it.id } shouldBe listOf(resourceGroupB.id)
            loaded.getValue(tenantB.id).environments.map { it.id } shouldBe listOf(environmentB.id)
        }

        @Test
        fun `breadcrumbs apply the caller's permissions`(modelTestbed: ModelTestbed) {
            val tenant = repository.create("acme", adminPermissions())
            val visibleGroup = modelTestbed.resourceGroupsRepository.create(tenant.id, "group-a", adminPermissions())
            modelTestbed.resourceGroupsRepository.create(tenant.id, "group-b", adminPermissions())
            val visibleEnvironment =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = tenant.id,
                        name = "env-a",
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            modelTestbed.environmentsRepository
                .create(
                    tenant = tenant.id,
                    name = "env-b",
                    publicDefault = false,
                    permissions = adminPermissions(),
                ).created()

            val loaded = repository.get(tenant.id, "srn:*:acme:group-a:env-a:*".parsePermissions())!!

            loaded.resourceGroups.map { it.id } shouldBe listOf(visibleGroup.id)
            loaded.environments.map { it.id } shouldBe listOf(visibleEnvironment.id)
        }

        @Test
        fun `list surfaces each tenant's latest status via the join`() {
            val acme = repository.create(randomName("tenant"), adminPermissions())
            val globex = repository.create(randomName("tenant"), adminPermissions())
            entityStatusRepository.updateStatus(acme.id, TenantStatus.pending)
            entityStatusRepository.updateStatus(acme.id, TenantStatus.idle)
            entityStatusRepository.updateStatus(globex.id, TenantStatus.error)

            val loaded = repository.list(adminPermissions())
            loaded.single { it.id == acme.id }.status.status shouldBe TenantStatus.idle
            loaded.single { it.id == globex.id }.status.status shouldBe TenantStatus.error
        }

        @Test
        fun `list defaults to unknown status when a tenant has no status row`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            repository
                .list(adminPermissions())
                .single { it.id == tenant.id }
                .status.status shouldBe TenantStatus.unknown
        }

        @Test
        fun `the status join surfaces the latest row even when timestamps tie`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            // Written in the same tick; the UUIDv7 id tie-breaks by insertion order.
            entityStatusRepository.updateStatus(tenant.id, TenantStatus.pending)
            entityStatusRepository.updateStatus(tenant.id, TenantStatus.idle)

            repository.get(tenant.id, adminPermissions())!!.status.status shouldBe TenantStatus.idle
        }

        @Test
        fun `the join surfaces health and status independently`() {
            val healthOnly = repository.create(randomName("tenant"), adminPermissions())
            val statusOnly = repository.create(randomName("tenant"), adminPermissions())
            entityHealthRepository.updateStatus(healthOnly.id, HealthStatus.healthy)
            entityStatusRepository.updateStatus(statusOnly.id, TenantStatus.idle)

            repository.get(healthOnly.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.healthy
                it.status.status shouldBe TenantStatus.unknown
            }
            repository.get(statusOnly.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unknown
                it.status.status shouldBe TenantStatus.idle
            }
        }

        @Test
        fun `requestDeletion records the request and is idempotent`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            repository.requestDeletion(tenant.id, adminPermissions()) shouldBe TenantDeletionResult.Requested
            repository
                .get(tenant.id, adminPermissions())
                .shouldNotBeNull()
                .let {
                    it.deletionRequested.shouldNotBeNull()
                    it.deleted.shouldBeNull()
                    it.isActive shouldBe true
                }

            repository.requestDeletion(tenant.id, adminPermissions()) shouldBe TenantDeletionResult.AlreadyRequested
        }

        @Test
        fun `requestDeletion answers NotFound for a tenant the permissions do not reach`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())
            val other = repository.create(randomName("tenant"), adminPermissions())

            val permissions = "srn:*:${other.name.name}:*:*:*".parsePermissions()

            repository.requestDeletion(tenant.id, permissions) shouldBe TenantDeletionResult.NotFound
            repository.get(tenant.id, adminPermissions())!!.deletionRequested.shouldBeNull()
        }

        // The wipe is what markDeleted records, so it takes only a tenant that was asked for.
        @Test
        fun `markDeleted takes only a requested tenant, and takes it once`() {
            val tenant = repository.create(randomName("tenant"), adminPermissions())

            repository.markDeleted(tenant.id) shouldBe false

            repository.requestDeletion(tenant.id, adminPermissions()) shouldBe TenantDeletionResult.Requested
            repository.markDeleted(tenant.id) shouldBe true
            repository.markDeleted(tenant.id) shouldBe false

            repository.get(tenant.id, adminPermissions()).shouldNotBeNull().let {
                it.deleted.shouldNotBeNull()
                it.isActive shouldBe false
            }

            // a wiped tenant is only waiting for its purge; a second request has nothing to ask for
            repository.requestDeletion(tenant.id, adminPermissions()) shouldBe TenantDeletionResult.NotActive
        }

        @Test
        fun `the pending list holds what the destroy job picks up at start`() {
            val untouched = repository.create(randomName("tenant"), adminPermissions())
            val requested = repository.create(randomName("tenant"), adminPermissions())
            val wiped = repository.create(randomName("tenant"), adminPermissions())

            repository.requestDeletion(requested.id, adminPermissions())
            repository.requestDeletion(wiped.id, adminPermissions())
            repository.markDeleted(wiped.id)

            repository.listPendingDeletion(adminPermissions()).map { it.id } shouldBe listOf(requested.id)
            repository.listActive(adminPermissions()).map { it.id } shouldBe listOf(untouched.id)
        }
    }
