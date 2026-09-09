package de.solidblocks.base.entities

import java.time.Instant

/**
 * Something that is removed in two steps: a delete request is recorded on the row, its destroy job
 * takes down what it holds, and the row is marked deleted when that is through. See "delete
 * request" in doc/GLOSSARY.md.
 *
 * Both ends are columns of the row rather than a status, because the request has to survive a
 * restart. Deployments, servers, environments and tenants work this way. A service does not: it is
 * soft-deleted in one step, because it provisions nothing of its own.
 *
 * This is what the jobs of an entity read to know whether they still own it: the jobs that keep the
 * entity as it should be stop at the request, and the destroy job stops at the completed delete.
 * `BaseEntityJob.isRetired` in the controller draws that line once for all of them.
 */
interface DeletableEntity {
    /**
     * When the delete was asked for; null while nobody asked. The entity is still active and holds
     * everything it holds until the destroy is through.
     */
    val deletionRequested: Instant?

    /** When the destroy was complete; null before. An entity with it set is history. */
    val deleted: Instant?

    /** Not deleted: it still holds what it holds. One merely requested is still active. */
    val isActive: Boolean get() = deleted == null

    /** The window the destroy job owns: the delete was asked for and is not through. */
    val isDeleting: Boolean get() = deletionRequested != null && deleted == null
}
