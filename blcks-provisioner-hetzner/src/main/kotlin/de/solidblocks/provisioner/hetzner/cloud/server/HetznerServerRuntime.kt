package de.solidblocks.provisioner.hetzner.cloud.server

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.api.endpoint.EndpointProtocol
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.EndpointResourceRuntime
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.hetzner.cloud.resources.ServerResponse
import de.solidblocks.hetzner.cloud.resources.ServerStatus
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeLookup
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeRuntime

class HetznerServerRuntime(
    val id: Long,
    val name: String,
    val status: ServerStatus,
    val image: String,
    val type: HetznerServerType,
    val location: HetznerLocation,
    labels: Map<String, String>,
    val volumes: List<HetznerVolumeRuntime>,
    val privateIpv4: String?,
    val publicIpv4: String?,
    override val endpoints: List<Endpoint>,
    override val sshPort: Int = 22,
) : BaseLabeledInfrastructureResourceRuntime(labels),
    EndpointResourceRuntime,
    ServerResourceRuntime {
    /** The private address is only reachable from inside the network, so ssh uses the public one. */
    override val ipAddress: String? get() = publicIpv4

    /** Hetzner installs the server's keys for root; its images create no other account. */
    override val sshUser = "root"

    /** A machine is given one storage volume, so the first attached one is it. */
    override val dataVolumeDevice: String? get() = volumes.firstOrNull()?.device

    override fun logText() = "server '$name'"
}

suspend fun ServerResponse.toRuntime(
    api: HetznerApi,
    context: ProvisionerLookupContext,
) = HetznerServerRuntime(
    this.id,
    this.name,
    this.status,
    this.image.name ?: "unknown",
    HetznerServerType.valueOf(this.type.name),
    HetznerLocation.valueOf(this.location.name),
    this.labels,
    this.volumes
        .mapNotNull { api.volumes.get(it) }
        .mapNotNull { context.lookup(HetznerVolumeLookup(it.name)) },
    this.privateNetwork.firstOrNull()?.ip,
    this.publicNetwork?.ipv4?.ip,
    this.publicNetwork
        ?.ipv4
        ?.ip
        ?.let { listOf(Endpoint(this.name, it, 22, EndpointProtocol.ssh)) }
        ?: emptyList(),
)
