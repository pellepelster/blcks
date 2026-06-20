package de.solidblocks.cloud.model.entities

import java.util.UUID

open class EntityId(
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
