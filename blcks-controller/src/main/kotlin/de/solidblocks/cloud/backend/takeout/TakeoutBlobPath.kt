package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.storage.BlobPath

fun takeoutBlobPath(
    tenant: TenantResourceId,
    id: TakeoutId,
) = BlobPath(tenant, emptyList(), listOf(StorageConstants.TAKEOUTS_DIRECTORY, "${id.uuid}.zip"))

fun takeoutBlobPath(takeout: TakeoutEntity) = takeoutBlobPath(takeout.tenant.resourceId, takeout.id)
