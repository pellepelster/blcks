package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecordProvisioner
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZoneProvisioner
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewallProvisioner
import de.solidblocks.provisioner.hetzner.cloud.floatingip.HetznerFloatingIpProvisioner
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkProvisioner
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetProvisioner
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerProvisioner
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKeyProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeProvisioner

/**
 * A [Provisioner] whose registry holds provisioners built for one run - close it when the run is
 * done, so the clients those provisioners share are released.
 */
class ScopedProvisioner(
    registry: ProvisionersRegistry,
    private val closeables: List<AutoCloseable>,
) : Provisioner(registry),
    AutoCloseable {
    override fun close() = closeables.forEach { it.close() }
}

/**
 * Builds the [Provisioner] a job works with. The provisioners registered as beans (libvirt, the
 * secret lookup) are always there; the ones whose construction needs a credential - a hetzner
 * provisioner carries its api token - exist per run, from whatever [ProviderCredentials] the job
 * resolved for its entity. Which is the point: the token belongs to the provider of the entity
 * under provisioning, so only the job knows it.
 */
class ProvisionerFactory(
    private val lookupProviders: List<ResourceLookupProvider<*, *>>,
    private val provisioners: List<ResourceProvisioner<*, *, *>>,
) {
    fun provisioner(credentials: List<ProviderCredentials> = emptyList()): ScopedProvisioner {
        val apis = credentials.map { credentialedApi(it) }
        val credentialedLookupProviders = apis.flatMap { it.lookupProviders }
        val credentialedProvisioners = apis.flatMap { it.provisioners }

        return ScopedProvisioner(
            ProvisionersRegistry(
                lookupProviders + credentialedLookupProviders,
                provisioners + credentialedProvisioners,
            ),
            apis.map { it.api },
        )
    }

    private data class CredentialedApi(
        val api: AutoCloseable,
        val lookupProviders: List<ResourceLookupProvider<*, *>>,
        val provisioners: List<ResourceProvisioner<*, *, *>>,
    )

    private fun credentialedApi(credentials: ProviderCredentials): CredentialedApi =
        when (credentials) {
            is ProviderCredentials.HetznerCloud -> {
                // one api for the whole set: the client it holds is what close() releases
                val api = HetznerApi(credentials.apiToken)
                CredentialedApi(
                    api,
                    lookupProviders = listOf(HetznerDnsZoneProvisioner(api)),
                    provisioners =
                        listOf(
                            HetznerSSHKeyProvisioner(api),
                            HetznerVolumeProvisioner(api),
                            HetznerNetworkProvisioner(api),
                            HetznerSubnetProvisioner(api),
                            HetznerServerProvisioner(api),
                            HetznerFirewallProvisioner(api),
                            HetznerFloatingIpProvisioner(api),
                            HetznerDnsRecordProvisioner(api),
                        ),
                )
            }
        }
}
