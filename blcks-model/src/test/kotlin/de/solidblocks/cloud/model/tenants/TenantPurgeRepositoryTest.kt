package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.encryptedWithDefaultKey
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.services.ServiceDeleteResult
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository.Companion.GLOBAL
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository.Companion.PURGED
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository.Companion.PURGED_WITHOUT_KEY
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class TenantPurgeRepositoryTest
    @Autowired
    constructor(
        private val repository: TenantPurgeRepository,
        private val dsl: DSLContext,
    ) {
        /** Liquibase's own bookkeeping, which belongs to no tenant and to no list. */
        private val liquibase = setOf("databasechangelog", "databasechangeloglock")

        /**
         * The three lists are held against the schema, not the other way round: a table added
         * without being placed in one of them fails here, on the day it is added, rather than on
         * the next wipe of a tenant that happens to have a row in it.
         */
        @Test
        fun `every table is purged, purged without a key, or global`() {
            val tables =
                dsl
                    .fetch(
                        "select table_name from information_schema.tables where table_schema = current_schema() and table_type = 'BASE TABLE'",
                    ).map {
                        it.get(0, String::class.java)
                    }.toSet() -
                    liquibase

            val placed = (PURGED + PURGED_WITHOUT_KEY + GLOBAL).map { it.name }
            placed shouldContainExactlyInAnyOrder placed.distinct()
            placed shouldContainExactlyInAnyOrder tables
        }

        /** What the purge deletes over foreign keys is exactly what the foreign keys reach from `tenants`. */
        @Test
        fun `PURGED is the closure of the foreign keys from tenants`() {
            val edges =
                dsl
                    .fetch(
                        """
                        select tc.table_name as child, ccu.table_name as parent
                        from information_schema.table_constraints tc
                        join information_schema.constraint_column_usage ccu
                          on ccu.constraint_name = tc.constraint_name and ccu.constraint_schema = tc.constraint_schema
                        where tc.constraint_type = 'FOREIGN KEY' and tc.table_schema = current_schema()
                        """.trimIndent(),
                    ).map { it.get("child", String::class.java) to it.get("parent", String::class.java) }
                    .toSet()

            val reachable = mutableSetOf("tenants")
            val queue = ArrayDeque(listOf("tenants"))
            while (queue.isNotEmpty()) {
                val parent = queue.removeFirst()
                edges
                    .filter { it.second == parent }
                    .map { it.first }
                    .filter(reachable::add)
                    .forEach(queue::add)
            }

            PURGED.map { it.name } shouldContainExactlyInAnyOrder reachable
            // and the other two lists are what is left, by construction of the first test
            PURGED_WITHOUT_KEY.map { it.name }.none { it in reachable } shouldBe true
        }

        /**
         * The testbed's wipe leaves nothing behind. A table it misses is what makes a run after
         * the first one impossible: the wipe is one transaction, so its rows fail the whole wipe
         * and the database stays as it was.
         */
        @Test
        fun `the testbed wipe empties every table`(modelTestbed: ModelTestbed) {
            modelTestbed.serviceFixture()
            modelTestbed.cleanAllTables()

            val nonEmpty = tables().filter { rowCount(it) > 0 }
            nonEmpty.shouldBeEmpty()
        }

        /** Liquibase's rows describe the schema, so a wipe that took them would break the next boot. */
        @Test
        fun `the testbed wipe keeps the liquibase changelog`(modelTestbed: ModelTestbed) {
            modelTestbed.cleanAllTables()

            rowCount("databasechangelog") shouldBeGreaterThan 0
        }

        private fun tables() =
            dsl
                .fetch(
                    "select table_name from information_schema.tables where table_schema = current_schema() and table_type = 'BASE TABLE'",
                ).map { it.get(0, String::class.java) }
                .toSet() - liquibase

        private fun rowCount(table: String) = dsl.fetchOne("select count(*) from \"$table\"")!!.get(0, Int::class.java)

        /**
         * A tenant with a row in every table it can have one in - the estate a real tenant
         * accumulates - goes in one purge, and leaves nothing behind in the tables no key reaches.
         */
        @Test
        fun `purge removes the whole estate of a tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val tenant = fixture.tenant
            val service = fixture.service
            val environment = fixture.environment

            val user = modelTestbed.userRepository.create("alice", randomName("sub"), tenant.id)
            val tenantServer = modelTestbed.serversRepository.create(fixture.serverType.id, "tenant-server", tenant.id, adminPermissions())

            // a second version, so the links and the artifact have one to hang off
            modelTestbed.servicesRepository.update(service.id, mapOf("round" to 1), adminPermissions())
            val linked =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("linked"),
                    "docker",
                    adminPermissions(),
                )
            modelTestbed.serviceLinksRepository.link(service.id, tenant.id, 1, listOf(linked.id))
            val artifact =
                modelTestbed.artifactsRepository.create(
                    ArtifactType.JavaSpringJar,
                    service.id,
                    filename = "app.jar",
                    contentType = "application/java-archive",
                    sizeBytes = 1024,
                    sha256 = "a".repeat(64),
                    permissions = adminPermissions(),
                )
            modelTestbed.serviceArtifactsRepository.link(service.id, 1, listOf(artifact.id))
            // a soft-deleted service is still rows: its configuration, its status
            val gone = modelTestbed.servicesRepository.create(fixture.resourceGroup.id, randomName("gone"), "docker", adminPermissions())
            modelTestbed.servicesRepository.markDeleted(gone.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

            val domain = modelTestbed.domainsRepository.create(tenant.id, "estate.example.com", adminPermissions()).shouldNotBeNull()
            modelTestbed.domainsRepository.assign(domain.id, service.id, environment.id, adminPermissions())

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    service.id,
                    environment.id,
                    adminPermissions(),
                    version = 1,
                )
            val takeout = modelTestbed.takeoutsRepository.create(deployment.id, adminPermissions())

            modelTestbed.secretsRepository.create(SecretType.EnvironmentSshPrivateKey, environment.id, encryptedWithDefaultKey("env"))
            modelTestbed.secretsRepository.create(SecretType.ServerSshPrivateKey, fixture.server.id, encryptedWithDefaultKey("server"))
            modelTestbed.secretsRepository.create(
                SecretType.PagesAccessKey,
                fixture.serviceEnvironment.id,
                encryptedWithDefaultKey("service"),
            )

            val device = modelTestbed.connectDevicesRepository.ensure(tenant.id, "laptop", "public-key", adminPermissions())
            modelTestbed.ansibleEventsRepository.create(deployment.resourceId, ProvisionerRunResourceId("run-1"), """{"event":"ok"}""")

            modelTestbed.entityStatusRepository.updateStatus(fixture.server.id, ServerStatus.idle)
            modelTestbed.entityHealthRepository.updateStatus(fixture.server.id, HealthStatus.healthy)
            modelTestbed.entityHealthRepository.updateStatus(domain.id, HealthStatus.healthy)

            // a line under every level, including the two the purge once missed: the server of an
            // environment, and a domain
            modelTestbed.activityLogsRepository.log(fixture.server, ActivityLogSeverity.info, "server", actor = user.id)
            modelTestbed.activityLogsRepository.log(domain, ActivityLogSeverity.info, "domain", actor = null)
            modelTestbed.activityLogsRepository.log(deployment, ActivityLogSeverity.info, "deployment", actor = null)
            modelTestbed.activityLogsRepository.log(device, ActivityLogSeverity.info, "device", actor = null)
            modelTestbed.activityLogsRepository.log(takeout, ActivityLogSeverity.info, "takeout", actor = null)

            val result = repository.purge(tenant.id)

            (PURGED + PURGED_WITHOUT_KEY).forEach { table ->
                withClue("rows left in ${table.name}") { dsl.fetchCount(table) shouldBe 0 }
            }
            // what the caller cleans up by id includes the server the environment held
            result.entityIds shouldContain fixture.server.id.uuid
            result.entityIds shouldContain tenantServer.id.uuid
            result.entityIds shouldContain takeout.id.uuid
        }

        @Test
        fun `purge leaves another tenant's estate alone`(modelTestbed: ModelTestbed) {
            val gone = modelTestbed.serviceFixture()
            val kept = modelTestbed.serviceFixture()
            val keptDomain = modelTestbed.domainsRepository.create(kept.tenant.id, "kept.example.com", adminPermissions()).shouldNotBeNull()
            val keptDevice = modelTestbed.connectDevicesRepository.ensure(kept.tenant.id, "laptop", "public-key", adminPermissions())
            modelTestbed.connectDevicesRepository.ensure(gone.tenant.id, "laptop", "public-key", adminPermissions())

            repository.purge(gone.tenant.id)

            modelTestbed.tenantsRepository.get(gone.tenant.id, adminPermissions()).shouldBeNull()
            modelTestbed.tenantsRepository.get(kept.tenant.id, adminPermissions()).shouldNotBeNull()
            modelTestbed.servicesRepository.get(kept.service.id, adminPermissions()).shouldNotBeNull()
            modelTestbed.environmentServersRepository.get(kept.server.id, adminPermissions()).shouldNotBeNull()
            modelTestbed.domainsRepository.get(keptDomain.id, adminPermissions()).shouldNotBeNull()
            modelTestbed.connectDevicesRepository.get(keptDevice.id, adminPermissions()).shouldNotBeNull()
            modelTestbed.servicesRepository.list(gone.tenant.id, adminPermissions()).shouldBeEmpty()
        }
    }
