package de.solidblocks.base.entities

import java.util.UUID

/**
 * Sealed, so the ids are a closed vocabulary: every one of them is declared in `EntityIds.kt` and
 * an id that identifies nothing in particular cannot be conjured up at a call site. Where the kind
 * genuinely is not known - an id read off a request path before anything resolved it - that is
 * [AnyEntityId], and it says so.
 */
sealed class EntityId(
    val uuid: UUID,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EntityId

        return uuid == other.uuid
    }

    override fun hashCode(): Int = uuid.hashCode()

    override fun toString() = uuid.toString()
}
