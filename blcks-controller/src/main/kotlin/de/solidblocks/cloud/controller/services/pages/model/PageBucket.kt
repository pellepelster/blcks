package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.services.ServiceEntity

/**
 * What a bucket name stands for: the page, and the environment whose content it holds.
 *
 * An instance may be answered out of memory (see `PageBucketResolver`), so a reader takes the ids
 * from it and reads what can change, such as the page's keys, live.
 */
data class PageBucket(
    val service: ServiceEntity,
    val environment: EnvironmentEntity,
)
