package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestDiffContext
import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtVm
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID

class AnsibleRolesProvisionerTest {
    private val provisioner = AnsibleRolesProvisioner(Ansible())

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
    fun `diff always returns up to date`() {
        runBlocking {
            val resource = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, listOf(CommonRole()))

            val diff = provisioner.diff(resource, TestDiffContext)
            diff.shouldBeInstanceOf<Success<ResourceDiff>>()

            diff.data.status shouldBe ResourceDiffStatus.up_to_date
            diff.data.changes.shouldBeEmpty()
            diff.data.needsRecreate() shouldBe false
        }
    }

    @Test
    fun `lookup returns null`() {
        runBlocking {
            provisioner.lookup(AnsibleRolesLookup("server1-ansible-roles"), TestLookupContext).shouldBeNull()
        }
    }
}
