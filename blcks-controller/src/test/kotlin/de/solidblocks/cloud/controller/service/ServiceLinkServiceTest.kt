package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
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
            server: EnvironmentServerEntity? = fixture.server,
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
                    server?.id,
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
        fun `a target on a server with a private address is handed over at that address`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            // what a provider with a network of ours gives a server: both addresses, and the
            // public one is not the one a service beside it reaches
            val server =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "database-server",
                    fixture.environment.id,
                    adminPermissions(),
                    privateIp = "10.0.1.7",
                )
            modelTestbed.serversRepository.updateIpAddresses(server.id, "203.0.113.5", null, adminPermissions())
            val target = postgres(modelTestbed, fixture, "database-1", server = server)
            modelTestbed.deploymentsRepository.create(target.id, fixture.environment.id, adminPermissions(), version = 0)
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            val variables = serviceLinkService.variables(source, link(target, "connection"), adminPermissions())

            variables shouldContainExactly mapOf("BLCKS_DATABASE_1_HOST" to "10.0.1.7", "BLCKS_DATABASE_1_PORT" to "5432")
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

        /** A machine of a provider of its own, so two of them are two `providers` rows. */
        private fun machine(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
            name: String,
        ): Pair<ProviderEntity, EnvironmentServerEntity> {
            val serverType = modelTestbed.serverTypeFixture()
            return serverType.provider to
                modelTestbed.environmentServersRepository.create(
                    serverType.serverType.id,
                    name,
                    fixture.environment.id,
                    adminPermissions(),
                )
        }

        /** The target as a service that runs in the fixture's environment. */
        private fun deploy(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
            target: ServiceEntity,
        ) = modelTestbed.deploymentsRepository.create(target.id, fixture.environment.id, adminPermissions(), version = 0)

        private fun placement(
            fixture: ModelTestbed.ServiceFixture,
            provider: ProviderEntity?,
        ) = DeploymentPlacement(fixture.environment, provider)

        @Test
        fun `a link to a target in the same environment on the same provider is allowed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1")
            deploy(modelTestbed, fixture, target)

            serviceLinkService
                .validatePlacement(
                    fixture.service,
                    link(target, "connection"),
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                ).shouldBeEmpty()
        }

        @Test
        fun `a link to a target on a machine of another provider is refused`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val (other, server) = machine(modelTestbed, fixture, "other-provider-server")
            val target = postgres(modelTestbed, fixture, "database-1", server = server)
            deploy(modelTestbed, fixture, target)

            val errors =
                serviceLinkService.validatePlacement(
                    fixture.service,
                    link(target, "connection"),
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                )

            errors.single().code shouldBe ErrorCodes.LINK_PROVIDER_MISMATCH
            errors.single().field shouldBe "links"
            errors.single().message shouldContain "the same provider"
            errors.single().message shouldContain other.name.name
        }

        @Test
        fun `a link to a target that does not run in the environment is refused`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            // the pair exists, which is the state an undeploy leaves behind - but nothing runs
            val target = postgres(modelTestbed, fixture, "database-1")

            val errors =
                serviceLinkService.validatePlacement(
                    fixture.service,
                    link(target, "connection"),
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                )

            errors.single().code shouldBe ErrorCodes.LINK_NOT_IN_ENVIRONMENT
            errors.single().message shouldContain "does not run in environment"
        }

        @Test
        fun `a target that runs on no machine is not held to the provider rule`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val target = postgres(modelTestbed, fixture, "database-1", server = null)
            deploy(modelTestbed, fixture, target)

            serviceLinkService
                .validatePlacement(
                    fixture.service,
                    link(target, "connection"),
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                ).shouldBeEmpty()
        }

        @Test
        fun `a service that runs on no machine of its own is not held to the provider rule`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val (_, server) = machine(modelTestbed, fixture, "other-provider-server")
            val target = postgres(modelTestbed, fixture, "database-1", server = server)
            deploy(modelTestbed, fixture, target)

            serviceLinkService
                .validatePlacement(
                    fixture.service,
                    link(target, "connection"),
                    placement(fixture, null),
                    "links",
                    adminPermissions(),
                ).shouldBeEmpty()
        }

        @Test
        fun `every link that cannot be resolved is named`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val (_, server) = machine(modelTestbed, fixture, "other-provider-server")
            val elsewhere = postgres(modelTestbed, fixture, "database-1", server = server)
            deploy(modelTestbed, fixture, elsewhere)
            val undeployed = postgres(modelTestbed, fixture, "database-2")

            val errors =
                serviceLinkService.validatePlacement(
                    fixture.service,
                    link(elsewhere, "connection") + link(undeployed, "connection"),
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                )

            errors.map { it.code } shouldContainExactly
                listOf(ErrorCodes.LINK_PROVIDER_MISMATCH, ErrorCodes.LINK_NOT_IN_ENVIRONMENT)
        }

        /**
         * The rule is held where the address is handed over as well, and not only when a
         * deployment is planned: [ServiceLinkService.validatePlacement] passes a side that holds
         * no machine yet, and either side can be made again on another provider after it passed.
         */
        @Test
        fun `a link whose target runs at another provider fails the resolution`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val (other, server) = machine(modelTestbed, fixture, "other-provider-server")
            val target = postgres(modelTestbed, fixture, "database-1", server = server)
            deploy(modelTestbed, fixture, target)
            val source =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            val message =
                shouldThrow<IllegalStateException> {
                    serviceLinkService.variables(source, link(target, "connection"), adminPermissions())
                }.message

            message shouldContain "the same provider"
            message shouldContain other.name.name
        }

        @Test
        fun `a link to a service that no longer exists is left to the configuration validation`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val links = listOf(ServiceLinkConfiguration(ServiceId(UUID.randomUUID()), setOf("connection")))

            serviceLinkService
                .validatePlacement(
                    fixture.service,
                    links,
                    placement(fixture, fixture.provider),
                    "links",
                    adminPermissions(),
                ).shouldBeEmpty()
        }
    }
