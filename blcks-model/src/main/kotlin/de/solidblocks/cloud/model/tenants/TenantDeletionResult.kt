package de.solidblocks.cloud.model.tenants

/**
 * What [TenantsRepository.requestDeletion] did, or why it did nothing. Typed rather than thrown so
 * a caller maps each refusal to its own error without reading a message; the shape
 * [de.solidblocks.cloud.model.environments.EnvironmentDeletionResult] set.
 *
 * A tenant refuses nothing of its own: everything below it goes with it, so there is no
 * counterpart to the environment's `HasServers`. The delete order is kept by the tenant's destroy
 * job, which takes the families of entities apart leaves first.
 */
sealed interface TenantDeletionResult {
    data object Requested : TenantDeletionResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : TenantDeletionResult

    /** The wipe is through; the row is only waiting for its purge. */
    data object NotActive : TenantDeletionResult

    /** Asked for before; the request stands and the destroy job is on it. */
    data object AlreadyRequested : TenantDeletionResult
}
