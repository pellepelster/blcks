package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

/**
 * Roles applied over ssh to whatever [server] resolves to, a libvirt domain or a hetzner server,
 * because all this needs is the address its runtime reports.
 *
 * The secrets come with the resource rather than off the server: which key opens a machine follows
 * from how it was created, and the two providers record that differently.
 *
 * [roles] is a block rather than a list, because not every input is known while the resource group
 * is built - a volume's device path is assigned when the volume is created. The block runs when the
 * roles are applied and looks up what it needs through its context.
 */
class AnsibleRoles(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    /**
     * The identity the machine answers with, pinned by every run: ansible reaches the machine
     * over the ssh command line, so this is written into a `known_hosts` file for the run.
     */
    val sshHostPublicKey: SecretLookup<*>,
    /**
     * What this role set is for, in one word: `machine`, `connect`, `deployment`.
     *
     * Several role sets apply to one machine, so the machine alone cannot tell them apart. The name
     * is the resource's identity, what an [AnsibleRolesLookup] resolves against, and for a run with
     * no deployment it is also the marker scope (see [AnsibleRolesProvisioner]). Two sets sharing a
     * name would each remove the other's markers, so both would diff as changed forever.
     */
    scope: String,
    /** Overrides the account [ServerResourceRuntime.sshUser] names; null uses whatever the image takes. */
    val user: String? = null,
    dependsOn: Set<BaseResource> = emptySet(),
    val roles: (ProvisionerLookupContext) -> List<TypedRole>,
) : BaseInfrastructureResource<AnsibleRolesRuntime>("${server.name}-$scope-ansible-roles", dependsOn + server) {
    override val lookupType = AnsibleRolesLookup::class

    /** Carries this resource, which is what a removal of the roles works from. */
    override fun asLookup() = AnsibleRolesLookup(name, this)

    override fun logText() = "ansible roles '$name'"

    companion object {
        /**
         * The scope of the roles a deployment applies to its machine. One per deployment group,
         * so the group's own name is what tells two deployments on one machine apart.
         */
        const val DEPLOYMENT_SCOPE = "deployment"
    }
}
