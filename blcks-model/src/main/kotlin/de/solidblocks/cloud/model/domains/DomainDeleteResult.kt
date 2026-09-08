package de.solidblocks.cloud.model.domains

/**
 * What [DomainsRepository.delete] did, or why it did nothing. Typed rather than thrown so a caller
 * maps each refusal to its own error without reading a message; the shape
 * [de.solidblocks.cloud.model.services.ServiceDeleteResult] set.
 */
sealed interface DomainDeleteResult {
    data object Deleted : DomainDeleteResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : DomainDeleteResult

    /**
     * A service still serves the domain. [assignment] is the one the delete saw under its lock, so
     * the refusal can name the service and the environment that block it.
     */
    data class Assigned(
        val assignment: DomainAssignment,
    ) : DomainDeleteResult
}
