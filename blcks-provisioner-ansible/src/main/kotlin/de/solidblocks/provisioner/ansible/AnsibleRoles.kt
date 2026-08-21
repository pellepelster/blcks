package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtVm

/**
 * Where the `http_notify` callback plugin should post the events of a role
 * application run, authenticated with the secret behind [token] when set.
 */
data class AnsibleHttpNotify(
    val url: String,
    val token: SecretLookup<*>? = null,
)

class AnsibleRoles(
    val vm: LibvirtVm,
    val roles: List<TypedRole>,
    val httpNotify: AnsibleHttpNotify? = null,
    val eventMetadata: Map<String, String> = emptyMap(),
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${vm.name}-ansible-roles", dependsOn + vm) {
    override val lookupType = AnsibleRolesLookup::class

    override fun asLookup() = AnsibleRolesLookup(name)
}
