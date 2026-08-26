package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

/**
 * Roles applied over ssh to whatever [server] resolves to - a libvirt domain or a hetzner server,
 * since the only thing this needs of either is the address its runtime reports.
 *
 * The credentials come with the resource rather than off the server: which key opens a machine is
 * a property of how it was created, and the two providers record that differently.
 *
 * [roles] is a block rather than a list because not every input a role needs is known while the
 * resource group is built - a volume's device path is assigned when the volume is created, and the
 * volume belongs to the machine's own group. The block runs when the roles are applied and looks
 * up what it needs through the context it is handed, so a role that depends on something resolved
 * says so itself instead of being patched up by whoever applies it.
 */
class AnsibleRoles(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    /** Overrides the account [ServerResourceRuntime.sshUser] names; null uses whatever the image takes. */
    val user: String? = null,
    dependsOn: Set<BaseResource> = emptySet(),
    val roles: (ProvisionerLookupContext) -> List<TypedRole>,
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${server.name}-ansible-roles", dependsOn + server) {
    override val lookupType = AnsibleRolesLookup::class

    override fun asLookup() = AnsibleRolesLookup(name)

    override fun logText() = "ansible roles '$name'"
}
