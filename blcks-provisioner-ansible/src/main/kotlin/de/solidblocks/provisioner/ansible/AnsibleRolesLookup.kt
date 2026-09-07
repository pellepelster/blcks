package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.api.resources.BaseResourceLookup

/**
 * [resource] is the [AnsibleRoles] this lookup was made from, when it was made from one: roles
 * leave nothing on a machine a lookup could find (see [AnsibleRolesProvisioner.lookup]), so
 * taking them off again needs the resource itself - the machine, its credentials and the roles.
 * A lookup built from a name alone resolves the resource in a group, and can remove nothing.
 */
class AnsibleRolesLookup(
    name: String,
    val resource: AnsibleRoles? = null,
) : BaseResourceLookup<AnsibleRolesRuntime>(name, emptySet()) {
    override fun logText() = "ansible roles '$name'"
}
