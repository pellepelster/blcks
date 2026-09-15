package de.solidblocks.provisioner.hetzner.cloud.volume

import de.solidblocks.cloud.api.DestroyableResourceProvisioner
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.resources.VolumeCreateRequest
import de.solidblocks.hetzner.cloud.resources.VolumeFormat
import de.solidblocks.hetzner.cloud.resources.VolumeUpdateRequest
import de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass

class HetznerVolumeProvisioner(
    api: HetznerApi,
) : BaseHetznerProvisioner(api),
    ResourceLookupProvider<HetznerVolumeLookup, HetznerVolumeRuntime>,
    ResourceProvisioner<HetznerVolume, HetznerVolumeRuntime, HetznerVolumeLookup>,
    DestroyableResourceProvisioner<HetznerVolumeLookup> {
    constructor(hcloudToken: String) : this(HetznerApi(hcloudToken))

    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: HetznerVolumeLookup,
        context: ProvisionerLookupContext,
    ) = lookupInternal(lookup)

    suspend fun lookupInternal(lookup: HetznerVolumeLookup) =
        api.volumes.get(lookup.name)?.let {
            HetznerVolumeRuntime(
                it.id,
                it.name,
                it.linuxDevice,
                it.server,
                it.labels,
                it.protection.delete,
            )
        }

    override suspend fun apply(
        resource: HetznerVolume,
        context: ProvisionerApplyContext,
    ): Result<HetznerVolumeRuntime> {
        val runtime = lookup(resource.asLookup(), context)

        logger.info { "creating volume '${resource.name}' with size ${resource.size.gigabytes()}" }
        val volume =
            if (runtime == null) {
                api.volumes.create(
                    VolumeCreateRequest(
                        resource.name,
                        resource.size.gigabytes(),
                        resource.location,
                        format = VolumeFormat.ext4,
                        automount = false,
                        resource.labels,
                    ),
                )
                lookup(resource.asLookup(), context)
            } else {
                runtime
            }

        if (volume == null) {
            return Error("error creating ${resource.logText()}")
        }

        val protect = api.volumes.changeDeleteProtection(volume.id, resource.protected)
        api.volumes.waitForAction(protect)

        api.volumes.update(volume.id, VolumeUpdateRequest(resource.name, resource.labels))

        return lookup(resource.asLookup(), context)?.let { Success(it) }
            ?: Error<HetznerVolumeRuntime>("error creating ${resource.logText()}")
    }

    override suspend fun diff(
        resource: HetznerVolume,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

        val deleteProtection =
            if (runtime.deleteProtected != resource.protected) {
                listOf(
                    ResourceDiffItem(
                        "delete protection",
                        changed = true,
                        expectedValue = resource.protected.toString(),
                        actualValue = runtime.deleteProtected.toString(),
                    ),
                )
            } else {
                emptyList()
            }

        val changes = createLabelDiff(resource, runtime) + deleteProtection

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(
                    resource,
                    up_to_date,
                )
            } else {
                ResourceDiff(
                    resource,
                    has_changes,
                    changes = changes,
                )
            },
        )
    }

    /**
     * The delete protection comes off first, because hetzner refuses the delete of a protected
     * volume with `PROTECTED`. Every machine volume is made protected (see
     * `HetznerServerResourcesFactory` in the controller), so without this the destroy of a server
     * never gets past its volume and the server is never removed. The destroy is the one place that may lift the protection: it runs only for a
     * resource the model no longer holds.
     *
     * The volume of a machine that has just gone stays attached for a moment, and an attached
     * volume refuses the delete too. That one needs no handling here: the destroy job repeats, and
     * the next pass finds the volume free.
     */
    override suspend fun destroy(
        lookup: HetznerVolumeLookup,
        context: ProvisionerDestroyContext,
    ) = lookupInternal(lookup)?.let {
        if (it.deleteProtected) {
            val unprotect = api.volumes.changeDeleteProtection(it.id, false)
            api.volumes.waitForAction(unprotect)
        }
        api.volumes.delete(it.id)
    } ?: false

    override val supportedLookupType: KClass<*> = HetznerVolumeLookup::class

    override val supportedResourceType: KClass<*> = HetznerVolume::class
}
