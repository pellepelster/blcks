package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.resources.BaseResourceLookup

interface DestroyableResourceProvisioner<LookupType : BaseResourceLookup<*>> {
    /**
     * Whether [destroy] is to be asked even when the lookup resolves to nothing. False by default:
     * what is not there needs no removal, and a destroy over a whole group skips it. True for a
     * provisioner whose resources leave no state a lookup can find - roles applied to a machine -
     * so its [destroy] is the only thing that can say whether there is something to remove, and
     * has to answer true for a machine that carries nothing of it.
     */
    val destroysWithoutLookup: Boolean get() = false

    suspend fun destroy(
        lookup: LookupType,
        context: ProvisionerDestroyContext,
    ): Boolean
}
