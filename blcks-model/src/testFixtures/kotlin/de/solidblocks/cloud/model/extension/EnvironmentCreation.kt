package de.solidblocks.cloud.model.extension

import de.solidblocks.cloud.model.environments.EnvironmentCreationResult
import de.solidblocks.cloud.model.environments.EnvironmentEntity

fun EnvironmentCreationResult.created(): EnvironmentEntity =
    when (this) {
        is EnvironmentCreationResult.Created -> environment
        else -> error("creating the environment was refused: $this")
    }
