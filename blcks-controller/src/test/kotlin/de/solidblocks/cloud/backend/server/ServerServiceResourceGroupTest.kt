package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The machine a server provisions as its own resource group. The fixture's server type sits on the
 * libvirt provider, so that is the machine that comes out; which resources each provider
 * contributes is [ServerResourcesFactory][de.solidblocks.cloud.controller.providers.ServerResourcesFactory]'s
 * own business and covered beside it. The resources are only built here, never applied.
 */
@BackendServiceTest
@DisableJobs
class ServerServiceResourceGroupTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val secretService: SecretService,
    ) {
        @Test
        fun `a server provisions its machine under its own name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            // the key pair a server gets when it is created
            secretService.create(SecretType.ServerSshPublicKey, fixture.server.id, "ssh-ed25519 AAAA public")
            secretService.create(SecretType.ServerSshPrivateKey, fixture.server.id, "the-private-key")

            val group = serverService.createResourceGroup(fixture.server)

            group.name shouldBe "server-${fixture.server.resourceId}"

            val vm = group.resources.filterIsInstance<LibvirtVm>().single()
            // the machine is called what the server entity is called, nothing re-derived
            vm.name shouldBe fixture.server.name.name
            // sized from the server type the server was created with
            vm.cpu shouldBe 2
            // 4096 MiB on the server type, GiB on the domain
            vm.memory shouldBe 4
            vm.disk shouldBe 40
            // cloud-init installs the public half when the domain boots, so it stays a lookup
            vm.sshPublicKey.type shouldBe SecretType.ServerSshPublicKey
            vm.sshPublicKey.scope shouldBe fixture.server.id

            // the machine reports its address back to the server entity when it is applied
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
    }
