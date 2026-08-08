package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobCleanupExtension
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.provider.ansible.AnsibleRoles
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
        "solidblocks.secret-keys.2=the-rotated-key",
    ],
)
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class)
class ServersServiceTest
    @Autowired
    constructor(
        private val serversService: ServersService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val environmentService: EnvironmentService,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun seedServerType(name: String) {
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            serverTypeService.create(name, "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
        }

        private fun createDeployment(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.TenantFixture,
            environment: EnvironmentId = fixture.environment.id,
        ): DeploymentEntity {
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(fixture.tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                modelTestbed.servicesRepository.create(resourceGroup.id, randomName("service"), "pages", adminPermissions())
            return modelTestbed.deploymentsRepository.create(service.id, environment, adminPermissions(), version = 1)
        }

        @Test
        fun `create provisions a server from the server type in the tenant's default environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")

            val view = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant))

            view.server.name.name shouldBe "web-1"
            view.serverType.name shouldBe ServerTypeName("cx21")
            val server = view.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            server.environment.tenant.id shouldBe fixture.tenant.id
            server.environment.id shouldBe
                environmentService
                    .getDefault(
                        fixture.tenant.id,
                        permissions(fixture.tenant),
                    )!!
                    .id

            val privateKey = modelTestbed.secretsRepository.get(SecretType.ServerSshPrivateKey, view.server.id)!!
            privateKey.secret.keyVersion shouldBe 2
            val privateKeyDecrypted = privateKey.secret.decrypt("the-rotated-key")
            privateKeyDecrypted shouldContain "BEGIN OPENSSH PRIVATE KEY"

            val publicKey = modelTestbed.secretsRepository.get(SecretType.ServerSshPublicKey, view.server.id)!!
            publicKey.secret.keyVersion shouldBe 2
            val publicKeyDecrypted = publicKey.secret.decrypt("the-rotated-key")
            publicKeyDecrypted shouldStartWith "ssh-ed25519 AAAA"

            serversService.sshPrivateKey(view.server.id, adminPermissions()) shouldBe privateKeyDecrypted
            serversService.sshPublicKey(view.server.id, adminPermissions()) shouldBe publicKeyDecrypted

            val apiSecret = modelTestbed.secretsRepository.get(SecretType.ServerApiSecret, view.server.id)!!
            apiSecret.secret.keyVersion shouldBe 2
            val apiSecretDecrypted = apiSecret.secret.decrypt("the-rotated-key")
            apiSecretDecrypted.shouldNotBeBlank()
            serversService.apiSecret(view.server.id, adminPermissions()) shouldBe apiSecretDecrypted
        }

        @Test
        fun `resolveApiSecret returns the server owning the token and null for unknown tokens`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val serverA = serversService.create(fixture.tenant.id, "web-a", "cx21", permissions(fixture.tenant)).server
            val serverB = serversService.create(fixture.tenant.id, "web-b", "cx21", permissions(fixture.tenant)).server

            val tokenA = serversService.apiSecret(serverA.id, adminPermissions())!!
            val tokenB = serversService.apiSecret(serverB.id, adminPermissions())!!

            serversService.resolveApiSecret(tokenA)!!.id shouldBe serverA.id
            serversService.resolveApiSecret(tokenB)!!.id shouldBe serverB.id
            serversService.resolveApiSecret("unknown-token") shouldBe null
        }

        @Test
        fun `createResourceGroup wires the ansible roles to the events endpoint with the server's api secret`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server =
                serversService
                    .create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant))
                    .server
                    .shouldBeInstanceOf<EnvironmentServerEntity>()

            val group = serversService.createResourceGroup(server)

            val ansibleRoles =
                group.resources
                    .filterIsInstance<AnsibleRoles>()
                    .single()

            val httpNotify = ansibleRoles.httpNotify!!
            httpNotify.url shouldBe "http://localhost:8080/api/v1/ansible/events"
            httpNotify.token!!.type shouldBe SecretType.ServerApiSecret
            httpNotify.token!!.scope shouldBe server.id

            ansibleRoles.eventMetadata shouldBe mapOf("server-resource-id" to server.resourceId.id)
        }

        @Test
        fun `create rejects an unknown server type`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            shouldThrow<IllegalArgumentException> {
                serversService.create(fixture.tenant.id, "web-1", "does-not-exist", permissions(fixture.tenant))
            }

            serversService.list(fixture.tenant.id, permissions(fixture.tenant)) shouldHaveSize 0
        }

        @Test
        fun `assignDeployment attaches an environment server to a deployment in the same environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant)).server
            val deployment = createDeployment(modelTestbed, fixture)

            val view = serversService.assignDeployment(server.id, deployment.id, permissions(fixture.tenant))

            view.server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .deployment
                .shouldNotBeNull()
                .id shouldBe deployment.id
            modelTestbed.deploymentsRepository
                .get(deployment.id, adminPermissions())!!
                .servers
                .map { it.id } shouldBe listOf(server.id)
        }

        @Test
        fun `assignDeployment rejects a deployment from a different environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant)).server
            val otherEnvironment =
                modelTestbed.environmentsRepository.create(
                    tenant = fixture.tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            val deployment = createDeployment(modelTestbed, fixture, otherEnvironment.id)

            shouldThrow<IllegalArgumentException> {
                serversService.assignDeployment(server.id, deployment.id, permissions(fixture.tenant))
            }
        }

        @Test
        fun `assignDeployment rejects a server that is not attached to an environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = modelTestbed.serverTypeFixture().serverType
            val tenantServer =
                modelTestbed.serversRepository.create(serverType.id, "tenant-server", fixture.tenant.id, adminPermissions())
            val deployment = createDeployment(modelTestbed, fixture)

            shouldThrow<IllegalArgumentException> {
                serversService.assignDeployment(tenantServer.id, deployment.id, permissions(fixture.tenant))
            }
        }

        @Test
        fun `assignDeployment rejects an unknown deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant)).server

            shouldThrow<IllegalArgumentException> {
                serversService.assignDeployment(server.id, DeploymentId(UUID.randomUUID()), permissions(fixture.tenant))
            }
        }

        @Test
        fun `assignDeployment rejects a superseded deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant)).server
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(fixture.tenant.id, randomName("resource-group"), adminPermissions())
            val service =
                modelTestbed.servicesRepository.create(resourceGroup.id, randomName("service"), "pages", adminPermissions())
            val superseded = modelTestbed.deploymentsRepository.create(service.id, fixture.environment.id, adminPermissions(), version = 1)
            modelTestbed.deploymentsRepository.create(service.id, fixture.environment.id, adminPermissions(), version = 1)

            shouldThrow<IllegalArgumentException> {
                serversService.assignDeployment(server.id, superseded.id, permissions(fixture.tenant))
            }
        }

        @Test
        fun `unassignDeployment clears the assignment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")
            val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant)).server
            val deployment = createDeployment(modelTestbed, fixture)
            serversService.assignDeployment(server.id, deployment.id, permissions(fixture.tenant))

            val view = serversService.unassignDeployment(server.id, permissions(fixture.tenant))

            view.server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .deployment
                .shouldBeNull()
        }

        @Test
        fun `list returns only the caller's tenant servers enriched with the server type`(modelTestbed: ModelTestbed) {
            val fixtureA = modelTestbed.tenantFixture()
            val fixtureB = modelTestbed.tenantFixture()
            seedServerType("cx21")
            serversService.create(fixtureA.tenant.id, "web-a", "cx21", permissions(fixtureA.tenant))
            serversService.create(fixtureB.tenant.id, "web-b", "cx21", permissions(fixtureB.tenant))

            val servers = serversService.list(fixtureA.tenant.id, permissions(fixtureA.tenant))

            servers shouldHaveSize 1
            servers.single().serverType.cpus shouldBe 2
            servers
                .single()
                .serverType.provider.type shouldBe "libvirt"
        }
    }
