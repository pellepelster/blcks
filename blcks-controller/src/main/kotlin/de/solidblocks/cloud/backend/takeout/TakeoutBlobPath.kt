package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.storage.BlobPath

/**
 * Where a takeout's archive lives: `tenants/<tenant>/takeouts/<takeout id>.zip`.
 *
 * Derived rather than stored, so the row can never point somewhere the bytes are not - and
 * because it is below the tenant's own directory, the tenant wipe takes the archives with it.
 * The rendered path is what `takeouts.path` has always held, so archives written before this
 * went through [de.solidblocks.storage.BinaryStorage] are still found here.
 */
fun takeoutBlobPath(
    tenant: TenantResourceId,
    id: TakeoutId,
) = BlobPath(tenant, emptyList(), listOf(ModelConstants.TAKEOUTS_DIRECTORY, "${id.uuid}.zip"))

fun takeoutBlobPath(takeout: TakeoutEntity) = takeoutBlobPath(takeout.tenant.resourceId, takeout.id)
