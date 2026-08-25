package de.solidblocks.cloud.api.resources

import de.solidblocks.cloud.api.endpoint.Endpoint

abstract class BaseLabeledInfrastructureResourceRuntime(
    val labels: Map<String, String>,
) : BaseInfrastructureResourceRuntime()

abstract class BaseInfrastructureResourceRuntime {
    open fun logText(): String = this.toString()
}

/**
 * A runtime describing a machine something can be applied to over ssh. How the address is come by
 * differs per provider - a libvirt domain reports one once it has booted, a hetzner server carries
 * its public one - but everything applied on top only needs to know where to connect.
 */
interface ServerResourceRuntime {
    /** Where the server is reachable, or null while it has no address yet. */
    val ipAddress: String?

    val sshPort: Int get() = 22

    /**
     * The account the provider's image accepts the server's key for - a hetzner image takes root,
     * the debian cloud images libvirt boots take `debian`. Whoever applies something over ssh has
     * no way of knowing that, so the runtime says.
     */
    val sshUser: String

    /**
     * The block device the machine's storage volume is attached at, or null when it has none.
     * Only the provider knows it - a volume's device path is assigned when the volume is created -
     * so whoever prepares the machine's storage takes it from here rather than being told.
     */
    val dataVolumeDevice: String? get() = null
}

interface EndpointResourceRuntime {
    val endpoints: List<Endpoint>
}
