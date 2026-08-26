package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class AnsibleRolesLookup(
    name: String,
) : BaseResourceLookup<AnsibleRolesRuntime>(name, emptySet()) {
    override fun logText() = "ansible roles '$name'"
}
