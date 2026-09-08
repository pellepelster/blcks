package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class AnsibleRolesTest {
    private val serverId = ServerId(UUID.randomUUID())

    private val vm =
        LibvirtVm(
            "server1",
            SecretLookup(SecretType.ServerSshPrivateKey, serverId),
            SecretLookup(SecretType.ServerSshPublicKey, serverId),
            SecretLookup(SecretType.ServerSshHostPrivateKey, serverId),
            SecretLookup(SecretType.ServerSshHostPublicKey, serverId),
            cpu = 1,
            memory = 1,
            disk = 4,
        )

    @Test
    fun `derives name and lookup from the server it applies to`() {
        val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { listOf(CommonRole()) }

        resource.name shouldBe "server1-machine-ansible-roles"
        resource.lookupType shouldBe AnsibleRolesLookup::class
        resource.asLookup().isLookupFor(resource) shouldBe true
        // the roles wait for the machine; lookups carry no identity, so the name is what links them
        resource.dependsOn
            .filterIsInstance<LibvirtVmLookup>()
            .single()
            .name shouldBe vm.name
    }

    /** Roles leave nothing a lookup finds, so a removal works from the resource the lookup carries. */
    @Test
    fun `the lookup carries the resource it was made from`() {
        val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { listOf(CommonRole()) }

        resource.asLookup().resource shouldBe resource
        AnsibleRolesLookup(resource.name).resource shouldBe null
    }
}
