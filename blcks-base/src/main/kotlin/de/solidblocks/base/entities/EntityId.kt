package de.solidblocks.base.entities

import java.util.UUID

/**
 * Sealed, so the ids are a closed vocabulary: every one is declared in `EntityIds.kt`, and an id
 * that identifies nothing cannot be made at a call site. Where the kind is genuinely unknown,
 * such as an id read off a request path, that is [AnyEntityId].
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
