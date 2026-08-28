package de.solidblocks.cloud.backend.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.jobs.DisableJobs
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
        ) = mapOf(
            JavaSpringService.LINKS to
                listOf(
                    mapOf(
                        ServiceLinkConfigurationOption.SERVICE to target.id.uuid.toString(),
                        ServiceLinkConfigurationOption.GROUPS to groups.toList(),
                    ),
                ),
        )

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
                        PostgresqlStandaloneService.VERSION to "17",
                        PostgresqlStandaloneService.DATABASES to databases.map { mapOf(PostgresqlStandaloneService.NAME to it) },
                    ),
                )
            secretService.create(SecretType.ServicePostgresqlPassword, service.id, "super-secret")
            databases.forEach { secretService.create(SecretType.ServicePostgresqlUserPassword(it), service.id, "$it-secret") }
            return service
        }

        @Test
        fun `a postgres instance offers its connection, its superuser and one group per database`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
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
            val fixture = modelTestbed.serviceFixture()

            serviceLinkService.groups(fixture.service.id, adminPermissions()).shouldNotBeNull() shouldBe emptyList()
        }

        @Test
        fun `the ticked groups resolve against the target's deployment in the same environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val target = postgres(modelTestbed, fixture, "database-1", databases = listOf("orders"))
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                target.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            val variables =
                serviceLinkService.variables(
                    source,
                    link(target, "connection", "database:orders"),
                    JavaSpringService.LINKS,
                    adminPermissions(),
                )

            // the admin group was not ticked, so the superuser is not handed over
            variables shouldContainExactly
                mapOf(
                    "BLCKS_DATABASE_1_HOST" to "10.0.0.5",
                    "BLCKS_DATABASE_1_PORT" to "5432",
                    "BLCKS_DATABASE_1_ORDERS_DATABASE" to "orders",
                    "BLCKS_DATABASE_1_ORDERS_USER" to "orders",
                    "BLCKS_DATABASE_1_ORDERS_PASSWORD" to "orders-secret",
                )
        }

        @Test
        fun `a target that is not deployed beside the source fails the resolution`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val target = postgres(modelTestbed, fixture, "database-1")
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, link(target, "connection"), JavaSpringService.LINKS, adminPermissions())
            }.message shouldContain "is not deployed in environment"
        }

        @Test
        fun `a group the target no longer offers fails the resolution rather than being skipped`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val target = postgres(modelTestbed, fixture, "database-1")
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                target.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, link(target, "database:gone"), JavaSpringService.LINKS, adminPermissions())
            }.message shouldContain "no longer offers link variable group 'database:gone'"
        }

        @Test
        fun `a link to an unknown service fails the resolution`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val configuration =
                mapOf(
                    JavaSpringService.LINKS to
                        listOf(
                            mapOf(
                                ServiceLinkConfigurationOption.SERVICE to UUID.randomUUID().toString(),
                                ServiceLinkConfigurationOption.GROUPS to listOf("connection"),
                            ),
                        ),
                )

            shouldThrow<IllegalStateException> {
                serviceLinkService.variables(source, configuration, JavaSpringService.LINKS, adminPermissions())
            }.message shouldContain "links to unknown service"
        }

        @Test
        fun `referencedServices lists every linked service, so the link rows can be written`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val target = postgres(modelTestbed, fixture, "database-1")

            serviceLinkService.referencedServices(link(target, "connection"), JavaSpringService.LINKS) shouldBe listOf(target.id)
            serviceLinkService.referencedServices(emptyMap<String, Any>(), JavaSpringService.LINKS) shouldBe emptyList<ServiceId>()
        }
    }
