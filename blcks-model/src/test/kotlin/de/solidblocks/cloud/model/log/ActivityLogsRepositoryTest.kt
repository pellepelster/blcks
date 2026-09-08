package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ActivityLogsRepositoryTest
    @Autowired
    constructor(
        private val repository: ActivityLogsRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val artifactsRepository: ArtifactsRepository,
        private val takeoutsRepository: TakeoutsRepository,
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
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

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
        fun `log of a domain entity records its tenant and the domain itself`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val domain = modelTestbed.domainsRepository.create(tenant.id, "log.example.com", adminPermissions()).shouldNotBeNull()

            val id = repository.log(domain, ActivityLogSeverity.info, "domain created", actor = null)

            val entry = repository.get(id, adminPermissions()).shouldNotBeNull()
            entry.tenant?.id shouldBe tenant.id
            entry.domain?.id shouldBe domain.id
            entry.resourceGroup.shouldBeNull()

            // Filed under its tenant alone, a domain's own log came back empty.
            repository.list(adminPermissions(), domain.id, 0, 10).entries.map { it.line } shouldBe listOf("domain created")
        }

        @Test
        fun `log of an artifact or a takeout files it under the service it belongs to`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val artifact =
                artifactsRepository.create(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    sizeBytes = 1024,
                    sha256 = "0".repeat(64),
                    adminPermissions(),
                )
            val takeout = takeoutsRepository.create(deployment.id, adminPermissions())

            repository.log(artifact, ActivityLogSeverity.info, "artifact uploaded", actor = null)
            repository.log(takeout, ActivityLogSeverity.info, "takeout requested", actor = null)

            repository.list(adminPermissions(), fixture.service.id, 0, 10).entries.map { it.line } shouldBe
                listOf("takeout requested", "artifact uploaded")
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

        /**
         * A service that runs in two environments has one log per environment, which is what a
         * reader of one of them asks for.
         */
        @Test
        fun `list narrows the entries to one environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            // the pair is what a deployment targets, and the first deployment of one makes it
            modelTestbed.serviceEnvironmentsRepository.create(fixture.service.id, other.id, adminPermissions())
            val here = deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val there = deploymentsRepository.create(fixture.service.id, other.id, adminPermissions(), version = 0)

            repository.log(here, ActivityLogSeverity.info, "rolled out here", actor = null)
            repository.log(there, ActivityLogSeverity.info, "rolled out there", actor = null)
            // the service's own line, which happened in no environment at all
            repository.log(fixture.service, ActivityLogSeverity.info, "service created", actor = null)

            repository.list(adminPermissions(), fixture.service.id, 0, 10).entries.map { it.line } shouldBe
                listOf("service created", "rolled out there", "rolled out here")

            repository
                .list(adminPermissions(), fixture.service.id, 0, 10, environment = fixture.environment.id)
                .entries
                .map { it.line } shouldBe listOf("rolled out here")

            // narrowing and not replacing the id: the other service in the same environment is
            // still not in this log
            val elsewhere = modelTestbed.serviceFixture()
            repository
                .list(adminPermissions(), elsewhere.service.id, 0, 10, environment = fixture.environment.id)
                .entries
                .shouldBeEmpty()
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

        @Test
        fun `log without a parent records the entry as its own root`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val id = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)

            repository
                .get(id, adminPermissions())
                .shouldNotBeNull()
                .parent
                .shouldBeNull()
            repository.dsl
                .select(ACTIVITY_LOG.ROOT)
                .from(ACTIVITY_LOG)
                .where(ACTIVITY_LOG.ID.eq(id.uuid))
                .fetchOne()!!
                .value1() shouldBe id.uuid
        }

        @Test
        fun `log with a parent inherits the root of its parent`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val root = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            val child = repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)
            val grandChild = repository.log(tenant, ActivityLogSeverity.info, "formatting disk", actor = null, parent = child)

            repository.get(child, adminPermissions()).shouldNotBeNull().parent shouldBe root
            repository.get(grandChild, adminPermissions()).shouldNotBeNull().parent shouldBe child

            val roots =
                repository.dsl
                    .select(ACTIVITY_LOG.ROOT)
                    .from(ACTIVITY_LOG)
                    .where(ACTIVITY_LOG.ID.`in`(root.uuid, child.uuid, grandChild.uuid))
                    .fetch()
                    .map { it.value1() }

            roots.toSet() shouldBe setOf(root.uuid)
        }

        @Test
        fun `list returns each root followed by its sub entries oldest first`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val first = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = first)
            repository.log(tenant, ActivityLogSeverity.info, "attaching disk", actor = null, parent = first)
            repository.log(tenant, ActivityLogSeverity.info, "deleting server", actor = null)

            val page = repository.list(adminPermissions(), tenant.id, 0, 10)

            page.entries.map { it.line } shouldBe
                listOf("deleting server", "creating server", "creating disk", "attaching disk")
        }

        @Test
        fun `list counts only root entries in the total`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val root = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)
            repository.log(tenant, ActivityLogSeverity.info, "attaching disk", actor = null, parent = root)

            val page = repository.list(adminPermissions(), tenant.id, 0, 10)

            page.total shouldBe 1
            page.entries shouldHaveSize 3
        }

        @Test
        fun `list keeps a tree whose root is older than the since timestamp`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val root = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            val child = repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)

            val childTimestamp = repository.get(child, adminPermissions()).shouldNotBeNull().timestamp
            repository.dsl
                .update(ACTIVITY_LOG)
                .set(ACTIVITY_LOG.TIMESTAMP, OffsetDateTime.ofInstant(childTimestamp, ZoneOffset.UTC).minusHours(1))
                .where(ACTIVITY_LOG.ID.eq(root.uuid))
                .execute()

            // A long running operation logs its start once and its steps for minutes afterwards, so
            // a poller asking for "everything since" must still get the entry they nest under.
            repository.list(adminPermissions(), tenant.id, 0, 10, since = childTimestamp).entries.map { it.line } shouldBe
                listOf("creating server", "creating disk")

            repository
                .list(adminPermissions(), tenant.id, 0, 10, since = childTimestamp.plusSeconds(60))
                .entries
                .shouldBeEmpty()
        }

        @Test
        fun `list returns a tree matched only by a sub entry's entity`(modelTestbed: ModelTestbed) {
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

            val root = repository.log(fixture.environment, ActivityLogSeverity.info, "applying environment", actor = null)
            repository.log(server, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)

            // The sub-entry is the only one recorded against the server, so matching roots alone
            // would drop it from the server's log entirely.
            repository.list(adminPermissions(), server.id, 0, 10).entries.map { it.line } shouldBe
                listOf("applying environment", "creating disk")
        }

        @Test
        fun `get finds a sub entry by its own id`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val root = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            val child = repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)

            repository.get(child, adminPermissions()).shouldNotBeNull().line shouldBe "creating disk"
        }

        @Test
        fun `deleting an entry deletes its sub entries`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())

            val root = repository.log(tenant, ActivityLogSeverity.info, "creating server", actor = null)
            val child = repository.log(tenant, ActivityLogSeverity.info, "creating disk", actor = null, parent = root)

            // TenantPurgeRepository deletes by an or over the entity columns and the actor, which can
            // match a root without matching its sub-entries - the cascade is what keeps that correct.
            repository.dsl
                .deleteFrom(ACTIVITY_LOG)
                .where(ACTIVITY_LOG.ID.eq(root.uuid))
                .execute()

            repository.get(child, adminPermissions()).shouldBeNull()
        }
    }
