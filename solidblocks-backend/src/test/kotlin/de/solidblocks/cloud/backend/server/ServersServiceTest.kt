package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.BackendTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.mockito.MockitoBean

@SpringBootTest(
    classes = [
        BackendTestConfiguration::class,
        TenantsService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        SecretService::class,
        ProviderService::class,
        ServerTypeService::class,
        ServersService::class,
        UserService::class,
        ActivityLogService::class,
        TenantProvisioner::class,
    ],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
        "solidblocks.secret-keys.2=the-rotated-key",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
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

        @Test
        fun `create provisions a server from the server type in the tenant's default environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            seedServerType("cx21")

            val view = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant))

            view.server.name shouldBe "web-1"
            view.serverType.name shouldBe ServerTypeName("cx21")
            view.server.tenant?.id shouldBe fixture.tenant.id
            view.server.environment?.id shouldBe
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
