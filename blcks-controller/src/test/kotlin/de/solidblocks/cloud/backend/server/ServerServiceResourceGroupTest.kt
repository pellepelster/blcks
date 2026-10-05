package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.SshdRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.TcpForwarding
import de.solidblocks.cloud.ansible.roles.WireguardRole
import de.solidblocks.cloud.api.TestRuntimeContext
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class ServerServiceResourceGroupTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val secretService: SecretService,
    ) {
        private fun serverSecrets(server: ServerId) {
            secretService.create(SecretType.ServerSshPublicKey, server, "ssh-ed25519 AAAA public")
            secretService.create(SecretType.ServerSshPrivateKey, server, "the-private-key")
            secretService.create(SecretType.ServerSshHostPrivateKey, server, "the-host-private-key")
            secretService.create(SecretType.ServerSshHostPublicKey, server, "ssh-ed25519 AAAA host")
        }

        private fun hetznerServerType(modelTestbed: ModelTestbed) =
            modelTestbed.serverTypesRepository.create(
                "cx23",
                modelTestbed.providersRepository.create(randomName("hetzner"), "hetzner-cloud", adminPermissions()).id,
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
                adminPermissions(),
            )

        private fun machineRuntime(device: String?) =
            object : ServerResourceRuntime {
                override val ipAddress = "10.0.0.1"
                override val sshUser = "debian"
                override val dataVolumeDevice = device
            }

        @Test
        fun `a server prepares its own base packages and storage`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            serverSecrets(fixture.server.id)
            secretService.create(
                SecretType.ServerWireguardPrivateKey,
                fixture.serviceEnvironmentServer!!,
                "the-wireguard-key",
            )

            val group = serverService.createResourceGroup(fixture.server)

            val ansible = group.resources.filterIsInstance<AnsibleRoles>()
            ansible.size shouldBe 2

            ansible.map { it.name }.toSet().size shouldBe 2

            val resolved = ansible.map { it.roles(TestRuntimeContext(machineRuntime("/dev/vdb"))) }

            val machine = resolved.single { roles -> roles.any { it is CommonRole } }
            machine.filterIsInstance<StorageRole>().single().volumeDevice shouldBe "/dev/vdb"
            machine.filterIsInstance<SshdRole>().single().tcpForwarding shouldBe TcpForwarding.LOCAL
            machine.size shouldBe 3

            resolved.single { roles -> roles.none { it is CommonRole } }.single().shouldBeInstanceOf<WireguardRole>()
        }

        @Test
        fun `a server provisions its machine under its resource name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            serverSecrets(fixture.server.id)

            val group = serverService.createResourceGroup(fixture.server)

            group.name shouldBe "server-${fixture.server.resourceId}"

            val vm = group.resources.filterIsInstance<LibvirtVm>().single()
            vm.name shouldBe ModelConstants.serverResourceName(fixture.server)
            vm.name shouldNotBe fixture.server.name.name
            vm.cpu shouldBe 2
            vm.memory shouldBe 4
            vm.disk shouldBe 40
            vm.sshPublicKey.type shouldBe SecretType.ServerSshPublicKey
            vm.sshPublicKey.scope shouldBe fixture.server.id
            vm.sshHostPrivateKey.type shouldBe SecretType.ServerSshHostPrivateKey
            vm.sshHostPrivateKey.scope shouldBe fixture.server.id
            vm.sshHostPublicKey.type shouldBe SecretType.ServerSshHostPublicKey
            vm.sshHostPublicKey.scope shouldBe fixture.server.id

            vm.afterApplyCallback.shouldNotBeNull().invoke(LibvirtVmRuntime(vm.name, true, "192.0.2.10", 2, 4, 40))
            serverService
                .get(fixture.server.id, adminPermissions())
                .shouldNotBeNull()
                .server.ipAddressV4 shouldBe "192.0.2.10"
        }

        @Test
        fun `a server without its key pair is refused rather than provisioned`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            shouldThrow<IllegalStateException> { serverService.createResourceGroup(fixture.server) }
        }

        @Test
        fun `a hetzner server joins the subnet of its environment at the address it was given`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = hetznerServerType(modelTestbed)

            val view = serverService.create(fixture.environment.id, "web-1", serverType.id, adminPermissions())

            val server = view.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            server.privateIp shouldBe "10.0.1.1"

            val machine =
                serverService
                    .createResourceGroup(server)
                    .resources
                    .filterIsInstance<HetznerServer>()
                    .single()

            machine.privateIp shouldBe "10.0.1.1"
            machine.subnet.shouldNotBeNull().name shouldBe PrivateNetwork.SUBNET
            machine.subnet
                .shouldNotBeNull()
                .network.name shouldBe ModelConstants.environmentResourceName(fixture.environment)
        }

        @Test
        fun `two servers of one environment take different addresses`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = hetznerServerType(modelTestbed)

            val first = serverService.create(fixture.environment.id, "web-1", serverType.id, adminPermissions())
            val second = serverService.create(fixture.environment.id, "web-2", serverType.id, adminPermissions())

            first.server.shouldBeInstanceOf<EnvironmentServerEntity>().privateIp shouldBe "10.0.1.1"
            second.server.shouldBeInstanceOf<EnvironmentServerEntity>().privateIp shouldBe "10.0.1.2"
        }

        @Test
        fun `a destroyed server gives its address back`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = hetznerServerType(modelTestbed)

            val first = serverService.create(fixture.environment.id, "web-1", serverType.id, adminPermissions())
            serverService.create(fixture.environment.id, "web-2", serverType.id, adminPermissions())

            modelTestbed.serversRepository.requestDeletion(first.server.id, adminPermissions())
            serverService
                .create(fixture.environment.id, "web-3", serverType.id, adminPermissions())
                .server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .privateIp shouldBe "10.0.1.3"

            modelTestbed.serversRepository.markDeleted(first.server.id) shouldBe true

            serverService
                .create(fixture.environment.id, "web-4", serverType.id, adminPermissions())
                .server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .privateIp shouldBe "10.0.1.1"
        }

        @Test
        fun `a libvirt server is given no private address`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            fixture.server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .privateIp
                .shouldBeNull()
        }
    }
