package de.solidblocks.cloud.api.resources

import de.solidblocks.cloud.api.endpoint.Endpoint

abstract class BaseLabeledInfrastructureResourceRuntime(
    val labels: Map<String, String>,
) : BaseInfrastructureResourceRuntime()

abstract class BaseInfrastructureResourceRuntime {
    open fun logText(): String = this.toString()
}

/**
 * A runtime describing a machine something can be applied to over ssh. Where the address comes from
 * differs per provider, but everything applied on top only needs to know where to connect.
 */
interface ServerResourceRuntime {
    /** Where the server is reachable, or null while it has no address yet. */
    val ipAddress: String?

    val sshPort: Int get() = 22

    /**
     * The account the provider's image accepts the server's key for: root on a hetzner image,
     * `debian` on the cloud images libvirt boots. Whoever applies over ssh cannot know it.
     */
    val sshUser: String

    /**
     * The block device the machine's storage volume is attached at, or null when it has none. Only
     * the provider knows it, because a device path is assigned when the volume is created.
     */
    val dataVolumeDevice: String? get() = null
}

interface EndpointResourceRuntime {
    val endpoints: List<Endpoint>
}
