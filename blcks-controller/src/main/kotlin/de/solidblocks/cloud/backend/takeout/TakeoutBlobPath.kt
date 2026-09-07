package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.storage.BlobPath

/**
 * Where a takeout's archive lives: `tenants/<tenant>/takeouts/<takeout id>.zip`.
 *
 * Derived rather than stored, so the row cannot point where the bytes are not, and below the
 * tenant's own directory, so the tenant wipe takes the archives with it. The rendered path is what
 * `takeouts.path` always held, so older archives are still found here.
 */
fun takeoutBlobPath(
    tenant: TenantResourceId,
    id: TakeoutId,
) = BlobPath(tenant, emptyList(), listOf(StorageConstants.TAKEOUTS_DIRECTORY, "${id.uuid}.zip"))

fun takeoutBlobPath(takeout: TakeoutEntity) = takeoutBlobPath(takeout.tenant.resourceId, takeout.id)
