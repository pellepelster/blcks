package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ActivityLogsRepositoryTest
    @Autowired
    constructor(
        private val repository: ActivityLogsRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val userRepository: UserRepository,
    ) {
        @Test
        fun `log of a server entity records the tenant, environment and server levels`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType =
                modelTestbed.serverTypesRepository.create(
                    randomName("server-type"),
                    modelTestbed.providersRepository.create(randomName("provider"), "libvirt", adminPermissions()).id,
                    cpus = 2,
                    memory = 4096,
                    diskSize = 40,
                    diskType = DiskType.SSD,
                    adminPermissions(),
                )
            val server =
                modelTestbed.environmentServersRepository.create(
                    serverType.id,
                    "test-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            val id = repository.log(server, ActivityLogSeverity.info, "server created", actor = null)

            val entry = repository.get(id, adminPermissions()).shouldNotBeNull()

            entry.severity shouldBe ActivityLogSeverity.info
            entry.line shouldBe "server created"
            entry.tenant?.id shouldBe fixture.tenant.id
            entry.environment?.id shouldBe fixture.environment.id
            entry.server?.id shouldBe server.id
            entry.resourceGroup.shouldBeNull()
            entry.service.shouldBeNull()
            entry.deployment.shouldBeNull()
            entry.actor.shouldBeNull()
        }

        @Test
        fun `log of a deployment entity records the full resource chain`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 1)

            val id = repository.log(deployment, ActivityLogSeverity.warning, "deployed", actor = null)

            val entry = repository.get(id, adminPermissions()).shouldNotBeNull()

            entry.tenant?.id shouldBe fixture.tenant.id
            entry.resourceGroup?.id shouldBe fixture.resourceGroup.id
            entry.environment?.id shouldBe fixture.environment.id
            entry.service?.id shouldBe fixture.service.id
            entry.deployment?.id shouldBe deployment.id
            entry.server.shouldBeNull()
        }

        @Test
        fun `log attributes the entry to the acting user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val user = userRepository.create(randomName("user"), UUID.randomUUID().toString(), tenant.id)

            val id = repository.log(tenant, ActivityLogSeverity.info, "tenant created", actor = user.id)

            repository.get(id, adminPermissions()).shouldNotBeNull().actor shouldBe user.id
        }

        @Test
        fun `list returns the entries for an id newest first`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            repository.log(tenant, ActivityLogSeverity.info, "first", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "second", actor = null)

            val page = repository.list(adminPermissions(), tenant.id, 0, 10)

            page.total shouldBe 2
            page.entries.map { it.line } shouldBe listOf("second", "first")
        }

        @Test
        fun `list only exposes entries the permissions grant access to`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val otherTenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            repository.log(tenant, ActivityLogSeverity.info, "scoped", actor = null)

            repository.list("srn:*:${tenant.name.name}:*:*:*".parsePermissions(), tenant.id, 0, 10).entries shouldHaveSize 1
            repository
                .list(
                    "srn:*:${otherTenant.name.name}:*:*:*".parsePermissions(),
                    tenant.id,
                    0,
                    10,
                ).entries shouldHaveSize 0
        }

        @Test
        fun `list filters entries by the since timestamp`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val id = repository.log(tenant, ActivityLogSeverity.info, "logged", actor = null)
            val entry = repository.get(id, adminPermissions()).shouldNotBeNull()

            repository.list(adminPermissions(), tenant.id, 0, 10, since = entry.timestamp).entries shouldHaveSize 1
            repository
                .list(
                    adminPermissions(),
                    tenant.id,
                    0,
                    10,
                    since = entry.timestamp.plusSeconds(60),
                ).entries shouldHaveSize 0
        }

        @Test
        fun `list paginates entries newest first across pages`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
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
