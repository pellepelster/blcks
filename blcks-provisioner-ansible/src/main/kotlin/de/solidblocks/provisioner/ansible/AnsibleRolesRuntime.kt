package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class AnsibleRolesRuntime(
    val appliedRoles: List<String>,
) : BaseInfrastructureResourceRuntime()
