package de.solidblocks.cloud.model.environments

/**
 * What [EnvironmentsRepository.create] made, or why it made nothing. Typed rather than thrown so a
 * caller maps each refusal to its own error without reading a message; the shape
 * [EnvironmentDeletionResult] set.
 *
 * A caller reads these as the decision, not as a second opinion: the repository holds the name and
 * the limit against a concurrent create, which a caller's own read cannot.
 */
sealed interface EnvironmentCreationResult {
    data class Created(
        val environment: EnvironmentEntity,
    ) : EnvironmentCreationResult

    /**
     * The tenant already holds as many environments that are not deleted as
     * `SolidblocksLimitsConfiguration.environmentsPerTenant` allows.
     */
    data object LimitReached : EnvironmentCreationResult

    /** Another environment of the tenant that is not deleted carries the name. */
    data object NameTaken : EnvironmentCreationResult
}
