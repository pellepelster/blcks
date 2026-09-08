package de.solidblocks.provisioner.hetzner.cloud.volume

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class HetznerVolumeLookup(
    name: String,
) : BaseResourceLookup<HetznerVolumeRuntime>(name, emptySet()) {
    override fun logText() = "volume '$name'"
}
