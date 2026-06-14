package de.solidblocks.model.entities

interface Entity<ID : EntityId> {
    val id: ID
}
