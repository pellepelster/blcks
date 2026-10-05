package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.services.ServiceEntity

data class PageBucket(
    val service: ServiceEntity,
    val environment: EnvironmentEntity,
)
