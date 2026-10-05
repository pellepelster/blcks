package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

class AnsibleRoles(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    val sshHostPublicKey: SecretLookup<*>,
    scope: String,
    val user: String? = null,
    val holdsData: Boolean = false,
    dependsOn: Set<BaseResource> = emptySet(),
    val roles: (ProvisionerLookupContext) -> List<TypedRole>,
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${server.name}-$scope-ansible-roles", dependsOn + server) {
    override val lookupType = AnsibleRolesLookup::class

    override fun asLookup() = AnsibleRolesLookup(name, this)

    override fun logText() = "ansible roles '$name'"

    companion object {
        const val DEPLOYMENT_SCOPE = "deployment"
    }
}
