package de.solidblocks.cloud.model.entities

interface NamedEntity<ID : EntityId, NAME : EntityName> : Entity<ID> {
    val name: NAME
}

interface NamedResourceEntity<ID : EntityId, RESOURCE : EntityResourceId, NAME : EntityName> : NamedEntity<ID, NAME> {
    val resourceId: RESOURCE

    fun toReference() = NamedResourceEntityReference(this.id, this.resourceId, this.name)
}

open class NamedResourceEntityReference<ID : EntityId, RESOURCE : EntityResourceId, NAME : EntityName>(
    val id: ID,
    val resourceId: RESOURCE,
    val name: NAME,
) {
    override fun toString(): String = "${id.uuid}/${resourceId.id} (${name.name})"
}

open class NamedEntityReference<ID : EntityId, NAME : EntityName>(
    val id: ID,
    val name: NAME,
) {
    override fun toString(): String = "${id.uuid} (${name.name})"
}

interface ResourceEntity<ID : EntityId, RESOURCE : EntityResourceId> : Entity<ID> {
    val resourceId: RESOURCE

    fun toReference() = ResourceEntityReference(this.id, this.resourceId)
}

open class ResourceEntityReference<ID : EntityId, RESOURCE : EntityResourceId>(
    val id: ID,
    val resourceId: RESOURCE,
) {
    override fun toString(): String = "${id.uuid}/${resourceId.id}"
}

fun NamedResourceEntity<*, *, *>.logText() =
    "${
        this::class.java.simpleName.replace("Entity", "").lowercase()
    } '${name.name}' (${resourceId.id})"

fun NamedResourceEntityReference<*, *, *>.logText() =
    "${
        this::class.java.simpleName.replace("Entity", "").lowercase()
    } '${name.name}' (${resourceId.id})"

fun NamedEntity<*, *>.logText() =
    "${
        this::class.java.simpleName.replace("Entity", "").lowercase()
    } '${name.name}' (${id.uuid})"
