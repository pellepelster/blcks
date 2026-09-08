package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.api.resources.BaseResourceLookup

/**
 * [resource] is the [AnsibleRoles] this lookup was made from, when it was. Roles leave nothing on a
 * machine a lookup could find (see [AnsibleRolesProvisioner.lookup]), so removing them needs the
 * resource itself: the machine, its secrets and the roles. A lookup built from a name alone
 * resolves the resource in a group and removes nothing.
 */
class AnsibleRolesLookup(
    name: String,
    val resource: AnsibleRoles? = null,
) : BaseResourceLookup<AnsibleRolesRuntime>(name, emptySet()) {
    override fun logText() = "ansible roles '$name'"
}
