package de.solidblocks.provisioner.hetzner.cloud.volume

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.provisioner.hetzner.utils.ByteSize

class HetznerVolume(
    name: String,
    val location: HetznerLocation,
    val size: ByteSize,
    labels: Map<String, String> = emptyMap(),
    val protected: Boolean = true,
) : BaseLabeledInfrastructureResource<HetznerVolumeRuntime>(name, emptySet(), labels) {
    override fun asLookup() = HetznerVolumeLookup(name)

    override fun logText() = "volume '$name'"

    override val lookupType = HetznerVolumeLookup::class
}
