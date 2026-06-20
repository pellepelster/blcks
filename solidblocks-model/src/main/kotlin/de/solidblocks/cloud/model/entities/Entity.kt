package de.solidblocks.cloud.model.entities

interface Entity<ID : EntityId> {
    val id: ID
}
