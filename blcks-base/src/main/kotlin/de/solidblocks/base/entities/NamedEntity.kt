package de.solidblocks.base.entities

/** Named, so the name is the handle - it is what a person picked and what they recognise. */
interface NamedEntity<ID : EntityId, NAME : EntityName> : Entity<ID> {
    val name: NAME
}

/**
 * Addressed by a resource id: short, stable, and what a person quotes when reporting something.
 * Without a name it is the best handle there is.
 */
interface ResourceEntity<ID : EntityId, RESOURCE : EntityResourceId> : Entity<ID> {
    val resourceId: RESOURCE
}

interface NamedResourceEntity<ID : EntityId, RESOURCE : EntityResourceId, NAME : EntityName> :
    NamedEntity<ID, NAME>,
    ResourceEntity<ID, RESOURCE>
