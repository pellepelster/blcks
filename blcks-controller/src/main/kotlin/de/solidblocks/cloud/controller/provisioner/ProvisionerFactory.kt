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

class ScopedProvisioner(
    registry: ProvisionersRegistry,
    private val closeables: List<AutoCloseable>,
    attributes: List<Any> = emptyList(),
) : Provisioner(registry, attributes),
    AutoCloseable {
    override fun close() = closeables.forEach { it.close() }
}

class ProvisionerFactory(
    private val lookupProviders: List<ResourceLookupProvider<*, *>>,
    private val provisioners: List<ResourceProvisioner<*, *, *>>,
    private val ansibleEventsUrl: String,
    private val lastRunSuccessful: (DeploymentResourceId) -> Boolean? = { null },
) {
    fun provisioner(
        credentials: List<ProviderCredentials> = emptyList(),
        ansibleTarget: AnsibleTarget? = null,
        runAttributes: List<Any> = emptyList(),
    ): ScopedProvisioner {
        val apis = credentials.map { credentialedApi(it) }
        val credentialedLookupProviders = apis.flatMap { it.lookupProviders }
        val credentialedProvisioners = apis.flatMap { it.provisioners }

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
