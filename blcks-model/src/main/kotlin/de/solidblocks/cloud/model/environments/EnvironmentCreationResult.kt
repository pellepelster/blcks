package de.solidblocks.cloud.model.environments

sealed interface EnvironmentCreationResult {
    data class Created(
        val environment: EnvironmentEntity,
    ) : EnvironmentCreationResult

    data object LimitReached : EnvironmentCreationResult

    data object NameTaken : EnvironmentCreationResult
}
