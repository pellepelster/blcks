package de.solidblocks.provisioner.hetzner.cloud.server

import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.provisioner.hetzner.cloud.floatingip.HetznerFloatingIpLookup
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetLookup
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKeyLookup
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeLookup

class HetznerServer(
    name: String,
    val location: HetznerLocation,
    val type: HetznerServerType,
    val userData: String,
    val volumes: Set<HetznerVolumeLookup> = emptySet(),
    val sshKeys: Set<HetznerSSHKeyLookup> = emptySet(),
    dependsOn: Set<BaseInfrastructureResource<*>> = emptySet(),
    labels: Map<String, String> = emptyMap(),
    val image: String = "debian-12",
    val subnet: HetznerSubnetLookup? = null,
    val privateIp: String? = null,
    val floatingIp: HetznerFloatingIpLookup? = null,
    val preApplyHook: ((LogContext) -> Result<Unit>)? = null,
    /** Invoked with the runtime every apply resolves - where a caller learns the machine's address. */
    val onApply: ((HetznerServerRuntime) -> Unit)? = null,
) : BaseLabeledInfrastructureResource<HetznerServerRuntime>(
        name,
        setOfNotNull(subnet, floatingIp) + volumes + sshKeys + dependsOn,
        labels,
        taintRequiresRecreate = true,
    ) {
    override fun asLookup() = HetznerServerLookup(name, dependsOn)

    override fun logText() =
        if (privateIp == null) {
            "server '$name'"
        } else {
            "server '$name' ($privateIp)"
        }

    override val lookupType = HetznerServerLookup::class
}
