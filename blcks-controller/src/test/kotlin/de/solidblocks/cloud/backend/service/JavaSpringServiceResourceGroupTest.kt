package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmRuntime
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * What a deployment of a java-spring service provisions. The fixture's server type sits on the
 * libvirt provider, so that is the machine that comes out; which resources each provider
 * contributes is [ServerResourcesFactory][de.solidblocks.cloud.controller.providers.ServerResourcesFactory]'s
 * own business and covered beside it. The resources are only built here, never applied.
 */
@BackendServiceTest
@DisableJobs
class JavaSpringServiceResourceGroupTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
        private val secretService: SecretService,
        private val serverService: ServerService,
    ) {
        @Test
        fun `a deployment without a server provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            javaSpringService.createResourceGroup(deployment).resources.shouldBeEmpty()
        }

        @Test
        fun `a deployment on a server provisions it with its key and the common role`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            // the key pair a server gets when it is created
            secretService.create(SecretType.ServerSshPublicKey, fixture.server.id, "ssh-ed25519 AAAA public")
            secretService.create(SecretType.ServerSshPrivateKey, fixture.server.id, "the-private-key")

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val group = javaSpringService.createResourceGroup(deployment)

            // what the machine is called at its provider: the name the deployment's pair derives
            val name = serverName(fixture.environment.tenant.name, fixture.environment.name, fixture.service.name)
            name shouldBe
                "${fixture.environment.tenant.name.name}-${fixture.environment.name.name}-${fixture.service.name.name}-default-0"

            val vm = group.resources.filterIsInstance<LibvirtVm>().single()
            vm.name shouldBe name
            // sized from the server type the deployment's server was created with
            vm.cpu shouldBe 2
            // 4096 MiB on the server type, GiB on the domain
            vm.memory shouldBe 4
            vm.disk shouldBe 40
            // cloud-init installs the public half when the domain boots, so it stays a lookup
            vm.sshPublicKey.type shouldBe SecretType.ServerSshPublicKey
            vm.sshPublicKey.scope shouldBe fixture.server.id

            // the machine reports its address back to the server entity when it is applied
            vm.afterApplyCallback.shouldNotBeNull().invoke(LibvirtVmRuntime(name, true, "192.0.2.10", 2, 4, 40))
            serverService
                .get(fixture.server.id, adminPermissions())
                .shouldNotBeNull()
                .server.ipAddressV4 shouldBe "192.0.2.10"

            val roles = group.resources.filterIsInstance<AnsibleRoles>().single()
            roles.roles.single().shouldBeInstanceOf<CommonRole>()
            // lookups carry no identity of their own; the name is what resolves them
            roles.server.isLookupFor(vm) shouldBe true
            roles.dependsOn shouldContain vm
            // resolved when the roles run, not read while the group is built
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }
    }
