package de.solidblocks.base.entities

interface NamedEntity<ID : EntityId, NAME : EntityName> : Entity<ID> {
    val name: NAME
}

interface ResourceEntity<ID : EntityId, RESOURCE : EntityResourceId> : Entity<ID> {
    val resourceId: RESOURCE
}

interface NamedResourceEntity<ID : EntityId, RESOURCE : EntityResourceId, NAME : EntityName> :
    NamedEntity<ID, NAME>,
    ResourceEntity<ID, RESOURCE>
