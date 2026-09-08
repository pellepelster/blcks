package de.solidblocks.cloud.backend.connect

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.WireguardRole
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedBackupRepository
import de.solidblocks.cloud.controller.testsupport.seedServerType
import de.solidblocks.cloud.controller.utils.EntityNotFoundException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.connect.ConnectNetwork
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.time.Instant
import java.util.UUID

@BackendServiceTest
class ConnectServiceTest
    @Autowired
    constructor(
        private val connectService: ConnectService,
        private val serviceService: ServiceService,
        private val deploymentService: DeploymentService,
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val environmentService: EnvironmentService,
        private val tenantService: TenantService,
        private val tenantProvisioner: TenantProvisioner,
        private val secretService: SecretService,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        @Test
        fun `connect enrolls the device and reports it as pending until the machine has it`() {
            val fixture = deployedPostgres()

            val access =
                connectService.connect(
                    fixture.tenant.id,
                    fixture.service,
                    null,
                    KEY_ONE,
                    "laptop",
                    fixture.tenant.permissions,
                )

            // Nothing has been applied to the machine, so the peer is not installed there yet.
            access.ready shouldBe false
            access.device.name.name shouldBe "laptop"
            access.device.address shouldBe "10.190.0.2"
            access.clientAddress shouldBe "10.190.0.2"
            access.peerAddress shouldBe ConnectNetwork.SERVER_ADDRESS
            access.endpointPort shouldBe ConnectNetwork.LISTEN_PORT
            access.serviceType shouldBe PostgresqlStandaloneService.TYPE
            access.serverPublicKey.shouldNotBeNull()
        }

        @Test
        fun `connect reports ready once the peer list was applied after the device was enrolled`() {
            val fixture = deployedPostgres()

            val first =
                connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            first.ready shouldBe false

            // what the apply job records when it has installed the peer list
            serverService.updateWireguardPeersApplied(fixture.server, Instant.now().plusSeconds(1))

            val second =
                connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            second.ready shouldBe true
            second.device.id shouldBe first.device.id
        }

        @Test
        fun `a device enrolled after the last apply is pending again`() {
            val fixture = deployedPostgres()

            serverService.updateWireguardPeersApplied(fixture.server, Instant.now())

            // enrolled after that apply, so the machine cannot be running a list that holds it
            val access =
                connectService.connect(fixture.tenant.id, fixture.service, null, KEY_TWO, "another", fixture.tenant.permissions)

            access.ready shouldBe false
        }

        @Test
        fun `connecting twice from one machine does not enrol it twice`() {
            val fixture = deployedPostgres()

            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)

            connectService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize 1
        }

        @Test
        fun `connect reports the ports the service manager exports`() {
            val fixture = deployedPostgres()

            val access =
                connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)

            access.ports shouldHaveSize 1
            access.ports.single().name shouldBe "postgresql"
            access.ports.single().port shouldBe PostgresqlStandaloneService.PORT
        }

        @Test
        fun `connect names the environments when the service runs in more than one`() {
            val fixture = deployedPostgres()
            deployAlsoInto(fixture, "staging")

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
                }

            // the environment is a field the request left out, not one it got wrong
            error.errors.single().code shouldBe ErrorCodes.REQUIRED
            error.errors.single().field shouldBe "environment"
            error.errors.single().message shouldContain "more than one environment"
            error.errors.single().message shouldContain "staging"
        }

        @Test
        fun `connect takes the environment it is given`() {
            val fixture = deployedPostgres()
            deployAlsoInto(fixture, "staging")

            val access =
                connectService.connect(fixture.tenant.id, fixture.service, "staging", KEY_ONE, "laptop", fixture.tenant.permissions)

            access.environmentName shouldBe "staging"
        }

        @Test
        fun `connect says which environments there are when the one named is not among them`() {
            val fixture = deployedPostgres()

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(fixture.tenant.id, fixture.service, "nowhere", KEY_ONE, "laptop", fixture.tenant.permissions)
                }

            error.errors.single().code shouldBe ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT
            error.errors.single().field shouldBe "environment"
            error.errors.single().message shouldContain "not deployed in environment 'nowhere'"
        }

        @Test
        fun `connect refuses a service that is not deployed anywhere`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(
                    tenant.id,
                    PostgresqlStandaloneService.TYPE,
                    "undeployed",
                    mapOf("version" to "18"),
                    tenant.permissions,
                )

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(tenant.id, service.id, null, KEY_ONE, "laptop", tenant.permissions)
                }

            error.errors.single().code shouldBe ErrorCodes.NO_ACTIVE_DEPLOYMENT
            error.errors.single().message shouldContain "not deployed anywhere"
        }

        @Test
        fun `connect refuses a service type that exports nothing`() {
            // pages serves through the ingress rather than on a machine of its own, so a tunnel to
            // it would reach nothing. Said before any machine is looked for, because a pages
            // service is never going to have one and "no machine yet" would be misleading.
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "site")

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(tenant.id, service.id, null, KEY_ONE, "laptop", tenant.permissions)
                }

            error.errors.single().code shouldBe ErrorCodes.CONNECT_NOT_SUPPORTED
            error.errors.single().message shouldContain "exports no ports"
            error.errors.single().message shouldContain PagesService.TYPE
        }

        @Test
        fun `connect refuses a key that is not a wireguard key`() {
            val fixture = deployedPostgres()

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(fixture.tenant.id, fixture.service, null, "not-a-key", "laptop", fixture.tenant.permissions)
                }

            // bound to the field that carried it, and without the key itself in the message
            error.errors.single().code shouldBe ErrorCodes.INVALID_VALUE
            error.errors.single().field shouldBe "publicKey"
        }

        @Test
        fun `connect refuses a device name the model could not store`() {
            val fixture = deployedPostgres()

            val error =
                shouldThrow<ValidationErrorsException> {
                    connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "not a name", fixture.tenant.permissions)
                }

            error.errors.single().code shouldBe ErrorCodes.PATTERN
            error.errors.single().field shouldBe "deviceName"
        }

        @Test
        fun `connect refuses an unknown service`() {
            val tenant = provisionTenant()

            // a service that is not there is a not found, the same as asking for it directly
            shouldThrow<EntityNotFoundException> {
                connectService.connect(tenant.id, ServiceId(newId()), null, KEY_ONE, "laptop", tenant.permissions)
            }
        }

        @Test
        fun `wireguardPeers is what every machine of the tenant is configured with`() {
            val fixture = deployedPostgres()
            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_TWO, "desktop", fixture.tenant.permissions)

            val peers = connectService.wireguardPeers(fixture.tenant.id, fixture.tenant.permissions)

            peers shouldHaveSize 2
            peers.map { it.publicKey }.toSet() shouldBe setOf(KEY_ONE, KEY_TWO)
            peers.map { it.address }.toSet() shouldBe setOf("10.190.0.2", "10.190.0.3")
            // named by the resource id, which is stable where a name a person chose is not
            peers.map { it.name }.toSet() shouldBe
                connectService.list(fixture.tenant.id, fixture.tenant.permissions).map { it.resourceId.id }.toSet()
        }

        @Test
        fun `wireguardPeers reads the same way twice, so the role fingerprint holds still`() {
            val fixture = deployedPostgres()
            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_TWO, "desktop", fixture.tenant.permissions)

            val first = WireguardRole(SERVER_KEY, ConnectNetwork.SERVER_INTERFACE_ADDRESS, peersOf(fixture))
            val second = WireguardRole(SERVER_KEY, ConnectNetwork.SERVER_INTERFACE_ADDRESS, peersOf(fixture))

            // A role that read differently on each query would never match the marker a machine
            // carries, and the roles would be applied again on every diff forever.
            RoleMarkers.of(listOf(first)) shouldBe RoleMarkers.of(listOf(second))
        }

        @Test
        fun `a device of another tenant is not a peer here`() {
            val fixture = deployedPostgres()
            val other = deployedPostgres()

            connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)
            connectService.connect(other.tenant.id, other.service, null, KEY_TWO, "laptop", other.tenant.permissions)

            connectService.wireguardPeers(fixture.tenant.id, fixture.tenant.permissions).map { it.publicKey } shouldBe
                listOf(KEY_ONE)
        }

        private fun peersOf(fixture: Fixture) = connectService.wireguardPeers(fixture.tenant.id, fixture.tenant.permissions)

        @Test
        fun `info reports the ports and the environments without enrolling anything`() {
            val fixture = deployedPostgres()

            val info = connectService.info(fixture.service, fixture.tenant.permissions)!!

            info.serviceName shouldBe "svc"
            info.serviceType shouldBe PostgresqlStandaloneService.TYPE
            info.ports.single().name shouldBe "postgresql"
            info.environments.single().name shouldBe "default"
            // the console has no device key, so looking at the page must not make a device
            connectService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize 0
        }

        @Test
        fun `info reports no ports for a service type that exports nothing`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "site")

            val info = connectService.info(service.id, tenant.permissions)!!

            info.ports shouldHaveSize 0
            info.serviceType shouldBe PagesService.TYPE
        }

        @Test
        fun `info reports every environment the service is deployed in`() {
            val fixture = deployedPostgres()
            deployAlsoInto(fixture, "staging")

            val info = connectService.info(fixture.service, fixture.tenant.permissions)!!

            info.environments.map { it.name }.toSet() shouldBe setOf("default", "staging")
        }

        @Test
        fun `info has nothing to say about an unknown service`() {
            val tenant = provisionTenant()

            connectService.info(ServiceId(newId()), tenant.permissions).shouldBeNull()
        }

        @Test
        fun `delete retires a device`() {
            val fixture = deployedPostgres()
            val access =
                connectService.connect(fixture.tenant.id, fixture.service, null, KEY_ONE, "laptop", fixture.tenant.permissions)

            connectService.delete(access.device.id, fixture.tenant.permissions) shouldBe true

            connectService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize 0
            connectService.delete(access.device.id, fixture.tenant.permissions) shouldBe false
        }

        private data class Fixture(
            val tenant: TenantEntity,
            val service: ServiceId,
            val server: ServerId,
            val serverType: ServerTypeId,
        )

        /** A second deployment of the fixture's service, in a new environment, on a machine of its own. */
        private fun deployAlsoInto(
            fixture: Fixture,
            environmentName: String,
        ) {
            val environment = environmentService.create(fixture.tenant.id, environmentName, false, fixture.tenant.permissions)
            seedBackupRepository(secretService, environment.id)
            val deployment =
                deploymentService.create(fixture.service, environment.id, null, fixture.tenant.permissions, fixture.serverType)

            deployment.server?.let { serverService.updateIpAddresses(it.id, "10.0.0.6", null, adminPermissions()) }
        }

        /** A tenant with its default resource group and environment, as registration makes one. */
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun deployedPostgres() = deployed(PostgresqlStandaloneService.TYPE, mapOf("version" to "18"))

        /** A service of [type], deployed into the tenant's default environment on a machine of its own. */
        private fun deployed(
            type: String,
            configuration: Map<String, Any>,
        ): Fixture {
            val tenant = provisionTenant()
            val serverType = seedServerType(providerService, serverTypeService, "cx21-${newId()}".take(20))
            val environment = environmentService.getDefault(tenant.id, tenant.permissions)!!
            seedBackupRepository(secretService, environment.id)

            val service = serviceService.create(tenant.id, type, "svc", configuration, tenant.permissions)
            val deployment = deploymentService.create(service.id, environment.id, null, tenant.permissions, serverType.id)

            val server =
                deployment.server?.id
                    ?: serverService
                        .list(environment.id, adminPermissions())
                        .first()
                        .server.id

            // No provisioner runs here, so the machine never reports an address of its own.
            serverService.updateIpAddresses(server, "10.0.0.5", null, adminPermissions())

            return Fixture(tenant, service.id, server, serverType.id)
        }

        companion object {
            private const val SERVER_KEY = "6KpcbTGP9EPvRTHtL5xNtj+8fKzp7Q3TnaZqvBpZg1Y="

            private const val KEY_ONE = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="

            private const val KEY_TWO = "TrMvSoP4jYQlY6RIzBgbssQqY3vxI2Pi+y71lOWWXX0="
        }
    }
