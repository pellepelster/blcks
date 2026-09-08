package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResourceLookup

interface DestroyableResourceProvisioner<LookupType : BaseResourceLookup<*>> {
    /**
     * Whether [destroy] is asked even when the lookup resolves to nothing. False by default,
     * because what is not there needs no removal. True for a provisioner whose resources leave no
     * state a lookup finds, such as roles on a machine: its [destroy] is then the only thing that
     * can say whether there is something to remove.
     */
    val destroysWithoutLookup: Boolean get() = false

    suspend fun destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean
}
