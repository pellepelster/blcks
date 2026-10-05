package de.solidblocks.base.entities

import java.time.Instant

interface DeletableEntity {
    val deletionRequested: Instant?

    val deleted: Instant?

    val isActive: Boolean get() = deleted == null

    val isDeleting: Boolean get() = deletionRequested != null && deleted == null
}
