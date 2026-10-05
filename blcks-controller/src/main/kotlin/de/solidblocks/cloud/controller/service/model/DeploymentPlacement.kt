package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.providers.ProviderEntity

data class DeploymentPlacement(
    val environment: EnvironmentEntity,
    val provider: ProviderEntity?,
)
