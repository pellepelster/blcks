package de.solidblocks.cloud.model.tenants

sealed interface TenantDeletionResult {
    data object Requested : TenantDeletionResult

    data object NotFound : TenantDeletionResult

    data object NotActive : TenantDeletionResult

    data object AlreadyRequested : TenantDeletionResult
}
