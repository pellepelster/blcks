package de.solidblocks.cloud.model.entities

interface Entity<ID : EntityId> {
    val id: ID
}

fun Entity<*>.logText() =
    when (this) {
        is NamedEntity<*, *> ->
            "${
                this::class.java.simpleName.replace("Entity", "").lowercase()
            } '${name.name}' (${id.uuid})"

        is NamedResourceEntity<*, *, *> ->
            "${
                this::class.java.simpleName.replace("Entity", "").lowercase()
            } '${name.name}' (${resourceId.id})"

        else -> "${this::class.java.simpleName.replace("Entity", "").lowercase()} (${id.uuid})"
    }
