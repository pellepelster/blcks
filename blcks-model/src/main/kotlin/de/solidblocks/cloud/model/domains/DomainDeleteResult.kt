package de.solidblocks.cloud.model.domains

sealed interface DomainDeleteResult {
    data object Deleted : DomainDeleteResult

    data object NotFound : DomainDeleteResult

    data class Assigned(
        val assignment: DomainAssignment,
    ) : DomainDeleteResult
}
