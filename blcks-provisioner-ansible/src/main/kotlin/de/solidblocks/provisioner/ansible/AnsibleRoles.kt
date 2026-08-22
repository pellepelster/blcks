package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

/**
 * Where the `http_notify` callback plugin should post the events of a role
 * application run, authenticated with the secret behind [token] when set.
 */
data class AnsibleHttpNotify(
    val url: String,
    val token: SecretLookup<*>? = null,
)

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
    val httpNotify: AnsibleHttpNotify? = null,
    val eventMetadata: Map<String, String> = emptyMap(),
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${server.name}-ansible-roles", dependsOn + server) {
    override val lookupType = AnsibleRolesLookup::class

    override fun asLookup() = AnsibleRolesLookup(name)

    companion object {
        /** Both providers' images ship the same unprivileged login. */
    }
}
