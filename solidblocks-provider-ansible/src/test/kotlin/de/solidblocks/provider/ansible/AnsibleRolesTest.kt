package de.solidblocks.provider.ansible

import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provider.libvirt.LibvirtVm
import io.kotest.matchers.collections.shouldContain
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
            cpu = 1,
            memory = 1,
            disk = 4,
        )

    @Test
    fun `derives name and lookup from the vm`() {
        val resource = AnsibleRoles(vm, listOf(CommonRole()))

        resource.name shouldBe "server1-ansible-roles"
        resource.lookupType shouldBe AnsibleRolesLookup::class
        resource.asLookup().isLookupFor(resource) shouldBe true
        resource.dependsOn shouldContain vm
    }
}
