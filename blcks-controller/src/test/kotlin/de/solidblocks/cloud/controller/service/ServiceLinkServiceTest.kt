package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * How a link turns into variables: the groups a postgres instance offers, named after it, and
 * the values a deployment beside it resolves them to - and the ways that resolution refuses.
 */
@BackendServiceTest
@DisableJobs
class ServiceLinkServiceTest
    @Autowired
    constructor(
        private val serviceLinkService: ServiceLinkService,
        private val secretService: SecretService,
    ) {
        private fun link(
            target: ServiceEntity,
            vararg groups: String,
        ) = listOf(ServiceLinkConfiguration(target.id, groups.toSet()))

        /** A postgres instance of the fixture's tenant, with the secrets its manager would have minted. */
        private fun postgres(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
            name: String,
            databases: List<String> = emptyList(),
        ): ServiceEntity {
            val service =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    name,
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(
                        PostgresqlStandaloneServiceConfig.VERSION to "17",
                        PostgresqlStandaloneServiceConfig.DATABASES to
                            databases.map {
                                mapOf(
                                    PostgresqlStandaloneServiceConfig.NAME to it,
                                )
                            },
                    ),
                )
            // the instance in the fixture's environment, which is the scope its passwords are
            // kept under - the same instance in another environment has its own. It is also what
            // pins the instance to the machine a link resolves its address from.
            val serviceEnvironment =
                modelTestbed.serviceEnvironmentsRepository.create(
                    service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    fixture.server.id,
                )

            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, serviceEnvironment.id, "super-secret")
            databases.forEach { database ->
                secretService.create(SecretType.ServicePostgresqlUserPassword(database), serviceEnvironment.id, "$database-secret")
                // the admin user blcks creates with the database, which is what a link hands over
                secretService.create(
                    SecretType.ServicePostgresqlUserPassword(PostgresqlStandaloneServiceConfig.adminUser(database)),
                    serviceEnvironment.id,
                    "$database-admin-secret",
                )
            }
            return service
        }

        @Test
        fun `a postgres instance offers its connection, its superuser and one group per database`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1", databases = listOf("orders"))

            val groups = serviceLinkService.groups(target.id, adminPermissions()).shouldNotBeNull()

            groups.map { it.group.id } shouldContainExactly listOf("connection", "admin", "database:orders")
            groups.flatMap { group -> group.variables.map { it.name } } shouldContainExactly
                listOf(
                    "BLCKS_DATABASE_1_HOST",
                    "BLCKS_DATABASE_1_PORT",
                    "BLCKS_DATABASE_1_ADMIN_USER",
                    "BLCKS_DATABASE_1_ADMIN_PASSWORD",
                    "BLCKS_DATABASE_1_ORDERS_DATABASE",
                    "BLCKS_DATABASE_1_ORDERS_USER",
                    "BLCKS_DATABASE_1_ORDERS_PASSWORD",
                )
            // the dialog can say a group carries a password without ever holding one
            groups.single { it.group.id == "admin" }.variables.map { it.variable.secret } shouldBe listOf(false, true)
        }

        @Test
        fun `a type nothing can link to offers no groups`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            serviceLinkService.groups(fixture.service.id, adminPermissions()).shouldNotBeNull() shouldBe emptyList()
        }

        @Test
        fun `the ticked groups resolve against the target's deployment in the same environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1", databases = listOf("orders"))
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                target.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            val variables =
                serviceLinkService.variables(source, link(target, "connection", "database:orders"), adminPermissions())

            // the admin group was not ticked, so the superuser is not handed over
            variables shouldContainExactly
                mapOf(
                    "BLCKS_DATABASE_1_HOST" to "10.0.0.5",
                    "BLCKS_DATABASE_1_PORT" to "5432",
                    "BLCKS_DATABASE_1_ORDERS_DATABASE" to "orders",
                    "BLCKS_DATABASE_1_ORDERS_USER" to "orders_admin",
                    "BLCKS_DATABASE_1_ORDERS_PASSWORD" to "orders-admin-secret",
                )
        }

        @Test
        fun `a target that is not deployed beside the source fails the resolution`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1")
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, link(target, "connection"), adminPermissions())
            }.message shouldContain "is not deployed in environment"
        }

        @Test
        fun `a group the target no longer offers fails the resolution rather than being skipped`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1")
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                target.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, link(target, "database:gone"), adminPermissions())
            }.message shouldContain "no longer offers link variable group 'database:gone'"
        }

        @Test
        fun `a link to an unknown service fails the resolution`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val links = listOf(ServiceLinkConfiguration(ServiceId(UUID.randomUUID()), setOf("connection")))

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, links, adminPermissions())
            }.message shouldContain "links to unknown service"
        }
    }
