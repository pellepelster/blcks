package de.solidblocks.provider.ansible

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

class AnsibleRolesLookup(
    name: String,
) : InfrastructureResourceLookup<AnsibleRolesRuntime>(name, emptySet())
