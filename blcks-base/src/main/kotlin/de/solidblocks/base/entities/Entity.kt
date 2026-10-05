package de.solidblocks.base.entities

interface Entity<ID : EntityId> {
    val id: ID

    fun logText(): String
}
