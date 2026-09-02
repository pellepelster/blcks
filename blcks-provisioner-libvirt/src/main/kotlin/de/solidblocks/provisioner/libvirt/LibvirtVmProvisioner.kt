package de.solidblocks.provisioner.libvirt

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
import de.solidblocks.cloud.api.ensureLookup
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class LibvirtVmProvisioner(
    private val wrapper: LibvirtWrapper,
) : ResourceLookupProvider<LibvirtVmLookup, LibvirtVmRuntime>,
    ResourceProvisioner<LibvirtVm, LibvirtVmRuntime, LibvirtVmLookup>,
    DestroyableResourceProvisioner<LibvirtVmLookup> {
    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: LibvirtVmLookup,
        context: ProvisionerLookupContext,
    ) = lookupInternal(lookup.name)

    private fun lookupInternal(name: String) =
        wrapper.lookup(name)?.let {
            LibvirtVmRuntime(it.name, it.running, it.ip, it.cpu, it.memory, it.disk, it.hasDataDisk)
        }

    override suspend fun apply(
        resource: LibvirtVm,
        context: ProvisionerApplyContext,
    ): Result<LibvirtVmRuntime> {
        if (lookupInternal(resource.name) == null) {
            logger.info {
                "creating ${resource.logText()} with ${resource.cpu} cpu(s), ${resource.memory}GiB memory, ${resource.disk}GiB disk"
            }

            val sshPrivateKey = context.ensureLookup(resource.sshPrivateKey)
            val sshPublicKey = context.ensureLookup(resource.sshPublicKey)
            val sshHostPrivateKey = context.ensureLookup(resource.sshHostPrivateKey)
            val sshHostPublicKey = context.ensureLookup(resource.sshHostPublicKey)

            wrapper.create(
                name = resource.name,
                cpu = resource.cpu,
                memory = resource.memory,
                disk = resource.disk,
                dataDisk = resource.dataDisk,
                sshPrivateKey = sshPrivateKey.value,
                sshPublicKey = sshPublicKey.value,
                sshHostPrivateKey = sshHostPrivateKey.value,
                sshHostPublicKey = sshHostPublicKey.value,
                image = resource.image,
                user = resource.user,
                network = resource.network,
            )
        }

        return lookupInternal(resource.name)?.let {
            resource.afterApplyCallback?.invoke(it)
            Success(it)
        } ?: Error("error creating ${resource.logText()}")
    }

    override suspend fun diff(
        resource: LibvirtVm,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookupInternal(resource.name) ?: return Success(ResourceDiff(resource, missing))

        // The wrapper can only create or destroy a domain, so any shape drift requires a recreate.
        val changes = mutableListOf<ResourceDiffItem>()
        if (runtime.cpu != resource.cpu) {
            changes +=
                ResourceDiffItem(
                    "cpu",
                    changed = true,
                    triggersRecreate = true,
                    expectedValue = resource.cpu,
                    actualValue = runtime.cpu,
                )
        }
        if (runtime.memory != resource.memory) {
            changes +=
                ResourceDiffItem(
                    "memory",
                    changed = true,
                    triggersRecreate = true,
                    expectedValue = resource.memory,
                    actualValue = runtime.memory,
                )
        }
        if (runtime.disk != resource.disk) {
            changes +=
                ResourceDiffItem(
                    "disk",
                    changed = true,
                    triggersRecreate = true,
                    expectedValue = resource.disk,
                    actualValue = runtime.disk,
                )
        }

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(
                    resource,
                    has_changes,
                    changes = changes,
                )
            },
        )
    }

    override suspend fun destroy(
        lookup: LibvirtVmLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        wrapper.destroy(lookup.name)
        return true
    }

    override val supportedLookupType: KClass<*> = LibvirtVmLookup::class

    override val supportedResourceType: KClass<*> = LibvirtVm::class
}
