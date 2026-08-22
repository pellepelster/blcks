package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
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
 */
class AnsibleRoles(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    val roles: List<TypedRole>,
    /** Overrides the account [ServerResourceRuntime.sshUser] names; null uses whatever the image takes. */
    val user: String? = null,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${server.name}-ansible-roles", dependsOn + server) {
    override val lookupType = AnsibleRolesLookup::class

    override fun asLookup() = AnsibleRolesLookup(name)
}
