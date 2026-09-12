package de.solidblocks.provisioner.hetzner.cloud.network

import de.solidblocks.cloud.api.*
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.resources.NetworkType
import de.solidblocks.hetzner.cloud.resources.NetworkZone
import de.solidblocks.hetzner.cloud.resources.NetworksSubnetCreateRequest
import de.solidblocks.hetzner.cloud.resources.NetworksSubnetDeleteRequest
import de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass

class HetznerSubnetProvisioner(
    api: HetznerApi,
) : BaseHetznerProvisioner(api),
    ResourceLookupProvider<HetznerSubnetLookup, HetznerSubnetRuntime>,
    ResourceProvisioner<HetznerSubnet, HetznerSubnetRuntime, HetznerSubnetLookup>,
    DestroyableResourceProvisioner<HetznerSubnetLookup> {
    constructor(hcloudToken: String) : this(HetznerApi(hcloudToken))

    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: HetznerSubnetLookup,
        context: ProvisionerLookupContext,
    ): HetznerSubnetRuntime? {
        val network = context.lookup(lookup.network)

        if (network == null) {
            logger.info { "${lookup.network.logText()} not found" }
            return null
        }

        logger.debug { "${network.logText()} has subnets '${network.subnets.joinToString(",")}'" }

        return network.subnets.singleOrNull { it.subnet == lookup.name }
    }

    override suspend fun apply(
        resource: HetznerSubnet,
        context: ProvisionerApplyContext,
    ): Result<HetznerSubnetRuntime> {
        val network =
            context.lookup(resource.network) ?: return Error("${resource.network.logText()} not found")

        if (network.subnets.none { it.subnet == resource.subnet }) {
            val response =
                api.networks.addSubnet(
                    network.id,
                    NetworksSubnetCreateRequest(
                        NetworkType.cloud,
                        resource.subnet,
                        NetworkZone.`eu-central`,
                    ),
                )
            api.networks.waitForAction(response)
        }

        return lookup(resource.asLookup(), context)?.let { Success(it) }
            ?: Error<HetznerSubnetRuntime>("error creating ${resource.logText()}")
    }

    override suspend fun diff(
        resource: HetznerSubnet,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val network = context.lookup(resource.network) ?: return Success(ResourceDiff(resource, missing))

        return Success(
            if (network.subnets.none { it.subnet == resource.subnet }) {
                ResourceDiff(resource, missing)
            } else {
                ResourceDiff(resource, up_to_date)
            },
        )
    }

    /**
     * Removes the subnet from the network it belongs to. A subnet whose network is already gone
     * reports as removed: deleting a network takes its subnets with it, thus nothing is left.
     *
     * A subnet no provisioner can destroy is not free of cost. The resource group of an environment
     * holds the subnet, and [de.solidblocks.cloud.controller.provisioner.Provisioner] reports a
     * resource it cannot destroy as left behind in the activity log of that environment - which the
     * network delete would make untrue.
     */
    override suspend fun destroy(
        lookup: HetznerSubnetLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        val network = context.lookup(lookup.network) ?: return true

        val response =
            api.networks.deleteSubnet(
                network.id,
                NetworksSubnetDeleteRequest(lookup.name, NetworkZone.`eu-central`),
            )

        return api.networks.waitForAction(response) {
            logger.info("waiting for the removal of ${lookup.logText()}")
        }
    }

    override val supportedLookupType: KClass<*> = HetznerSubnetLookup::class

    override val supportedResourceType: KClass<*> = HetznerSubnet::class
}
