package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

private fun randomName() = "a-" + UUID.randomUUID().toString().replace("-", "")

class ActivityLogsRepositoryTest
    @Autowired
    constructor(
        private val repository: ActivityLogsRepository,
        private val serversRepository: ServersRepository,
        private val serverTypesRepository: ServerTypesRepository,
        private val providersRepository: ProvidersRepository,
        private val tenantsRepository: TenantsRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val resourceGroupsRepository: ResourceGroupsRepository,
        private val servicesRepository: ServicesRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val userRepository: UserRepository,
        dsl: DSLContext,
    ) : ModelRepositoryTest(dsl) {
        private fun createEnvironment(tenant: de.solidblocks.cloud.model.entities.TenantId) =
            environmentsRepository.create(
                tenant = tenant,
                name = randomName(),
                sshPrivateKey = "private",
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )

        @Test
        fun `log of a server entity records the tenant, environment and server levels`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val environment = createEnvironment(tenant.id)
            val serverType =
                serverTypesRepository.create(
                    randomName(),
                    providersRepository.create(randomName(), "libvirt", adminPermissions()).id,
                    cpus = 2,
                    memory = 4096,
                    diskSize = 40,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )
            val server = serversRepository.create(serverType.id, tenant.id, environment.id, adminPermissions())

            val entry = repository.log(server, ActivityLogSeverity.info, "server created", actor = null)

            entry.severity shouldBe ActivityLogSeverity.info
            entry.line shouldBe "server created"
            entry.tenant?.id shouldBe tenant.id
            entry.environment?.id shouldBe environment.id
            entry.server?.id shouldBe server.id
            entry.resourceGroup.shouldBeNull()
            entry.service.shouldBeNull()
            entry.deployment.shouldBeNull()
            entry.actor.shouldBeNull()
        }

        @Test
        fun `log of a deployment entity records the full resource chain`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = servicesRepository.create(resourceGroup.id, randomName(), "docker", adminPermissions())
            val environment = createEnvironment(tenant.id)
            val deployment = deploymentsRepository.create(service.id, environment.id, adminPermissions())

            val entry = repository.log(deployment, ActivityLogSeverity.warning, "deployed", actor = null)

            entry.tenant?.id shouldBe tenant.id
            entry.resourceGroup?.id shouldBe resourceGroup.id
            entry.environment?.id shouldBe environment.id
            entry.service?.id shouldBe service.id
            entry.deployment?.id shouldBe deployment.id
            entry.server.shouldBeNull()
        }

        @Test
        fun `log attributes the entry to the acting user`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val user = userRepository.create(randomName(), UUID.randomUUID().toString(), tenant.id)

            val entry = repository.log(tenant, ActivityLogSeverity.info, "tenant created", actor = user.id)

            entry.actor shouldBe user.id
            repository.get(entry.id, adminPermissions()).shouldNotBeNull().actor shouldBe user.id
        }

        @Test
        fun `list returns the entries for an id newest first`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())

            repository.log(tenant, ActivityLogSeverity.info, "first", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "second", actor = null)

            val page = repository.list(adminPermissions(), tenant.id, 0, 10)

            page.total shouldBe 2
            page.entries.map { it.line } shouldBe listOf("second", "first")
        }

        @Test
        fun `list only exposes entries the permissions grant access to`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val otherTenant = tenantsRepository.create(randomName(), adminPermissions())
            repository.log(tenant, ActivityLogSeverity.info, "scoped", actor = null)

            repository.list("srn:${tenant.name.name}:*:*".parsePermissions(), tenant.id, 0, 10).entries shouldHaveSize 1
            repository.list("srn:${otherTenant.name.name}:*:*".parsePermissions(), tenant.id, 0, 10).entries shouldHaveSize 0
        }

        @Test
        fun `list filters entries by the since timestamp`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val entry = repository.log(tenant, ActivityLogSeverity.info, "logged", actor = null)

            repository.list(adminPermissions(), tenant.id, 0, 10, since = entry.timestamp).entries shouldHaveSize 1
            repository.list(adminPermissions(), tenant.id, 0, 10, since = entry.timestamp.plusSeconds(60)).entries shouldHaveSize 0
        }

        @Test
        fun `list paginates entries newest first across pages`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            repository.log(tenant, ActivityLogSeverity.info, "first", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "second", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "third", actor = null)

            val firstPage = repository.list(adminPermissions(), tenant.id, 0, 2)
            firstPage.total shouldBe 3
            firstPage.entries.map { it.line } shouldBe listOf("third", "second")

            val secondPage = repository.list(adminPermissions(), tenant.id, 1, 2)
            secondPage.total shouldBe 3
            secondPage.entries.map { it.line } shouldBe listOf("first")
        }
    }
