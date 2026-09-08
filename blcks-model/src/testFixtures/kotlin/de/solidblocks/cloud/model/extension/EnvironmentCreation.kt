package de.solidblocks.cloud.model.extension

import de.solidblocks.cloud.model.environments.EnvironmentCreationResult
import de.solidblocks.cloud.model.environments.EnvironmentEntity

/**
 * The environment a test meant to create. A test that sets one up has already decided the name is
 * free and the tenant has room, so a refusal is a broken fixture rather than a case to handle.
 */
fun EnvironmentCreationResult.created(): EnvironmentEntity =
    when (this) {
        is EnvironmentCreationResult.Created -> environment
        else -> error("creating the environment was refused: $this")
    }
