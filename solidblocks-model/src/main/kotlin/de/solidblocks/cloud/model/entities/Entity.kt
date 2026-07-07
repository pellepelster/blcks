package de.solidblocks.cloud.model.entities

interface Entity<ID : EntityId> {
    val id: ID
}

private fun Any.logPrefix() =
    this::class.java.simpleName
        .replace("Entity", "")
        .lowercase()

fun Entity<*>.logText() =
    when (this) {
        is NamedResourceEntity<*, *, *> -> "${logPrefix()} '${name.name}' (${resourceId.id})"
        is NamedEntity<*, *> -> "${logPrefix()} '${name.name}' (${id.uuid})"
        else -> "${logPrefix()} (${id.uuid})"
    }

fun NamedResourceEntityReference<*, *, *>.logText() = "${logPrefix()} '${name.name}' (${resourceId.id})"
