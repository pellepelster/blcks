package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.provisioner.ansible.AnsibleRun
import de.solidblocks.provisioner.ansible.PreviousRun
import de.solidblocks.provisioner.aws.iam.AwsIamUserProvisioner
import de.solidblocks.provisioner.aws.s3.AwsS3BucketProvisioner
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
    attributes: List<Any> = emptyList(),
) : Provisioner(registry, attributes),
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
    private val ansibleEventsUrl: String,
    /** Whether the deployment's previous run went through (null: never ran); asked per build. */
    private val lastRunSuccessful: (DeploymentResourceId) -> Boolean? = { null },
) {
    /**
     * The provisioner for one run. [ansibleTarget] is what the ansible provisioner reports under:
     * the run id is minted here, because "one run" is exactly the scope of this call - a second
     * call gets a second id, and everything one run reports shares one.
     */
    fun provisioner(
        credentials: List<ProviderCredentials> = emptyList(),
        ansibleTarget: AnsibleTarget? = null,
        runAttributes: List<Any> = emptyList(),
    ): ScopedProvisioner {
        val apis = credentials.map { credentialedApi(it) }
        val credentialedLookupProviders = apis.flatMap { it.lookupProviders }
        val credentialedProvisioners = apis.flatMap { it.provisioners }

        // Resolved when the provisioner is built, which is immediately before it diffs: the
        // previous run cannot change in between, because runs of one deployment never overlap.
        // Both travel to the ansible provisioner as run attributes on the contexts; without a
        // target neither is present, and the provisioner falls back to its untracked behaviour.
        val attributes =
            runAttributes +
                ansibleTarget
                    ?.let { target ->
                        listOf(
                            AnsibleRun(
                                ansibleEventsUrl,
                                target.notifyToken,
                                target.deploymentResourceId,
                                ProvisionerRunResourceId(newResourceId()),
                            ),
                            when (lastRunSuccessful(target.deploymentResourceId)) {
                                null -> PreviousRun.NONE
                                true -> PreviousRun.SUCCEEDED
                                false -> PreviousRun.FAILED
                            },
                        )
                    }.orEmpty()

        return ScopedProvisioner(
            ProvisionersRegistry(
                lookupProviders + credentialedLookupProviders,
                provisioners + credentialedProvisioners,
            ),
            apis.map { it.api },
            attributes,
        )
    }

    private data class CredentialedApi(
        val api: AutoCloseable,
        val lookupProviders: List<ResourceLookupProvider<*, *>>,
        val provisioners: List<ResourceProvisioner<*, *, *>>,
    )

    private fun credentialedApi(credentials: ProviderCredentials): CredentialedApi =
        when (credentials) {
            is ProviderCredentials.Aws -> {
                // the aws clients are built per call and closed there, so the set has nothing
                // that outlives the run to release
                CredentialedApi(
                    AutoCloseable { },
                    lookupProviders = emptyList(),
                    provisioners =
                        listOf(
                            AwsS3BucketProvisioner(credentials.accessKeyId, credentials.secretAccessKey, credentials.region),
                            AwsIamUserProvisioner(credentials.accessKeyId, credentials.secretAccessKey),
                        ),
                )
            }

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
