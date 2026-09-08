package de.solidblocks.provisioner.hetzner.cloud.ssh

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerSSHKeyLookup(
    name: String,
) : BaseResourceLookup<HetznerSSHKeyRuntime>(name, emptySet()) {
    override fun logText() = "SSH key '$name'"
}
