package de.solidblocks.model.entities

open class EntityName(
    val name: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EntityName

        return name == other.name
    }

    override fun hashCode(): Int = name.hashCode()

    override fun toString() = name
}

class TenantName(
    name: String,
) : EntityName(name)

class ResourceGroupName(
    name: String,
) : EntityName(name)

class EnvironmentName(
    name: String,
) : EntityName(name)

class ServiceName(
    name: String,
) : EntityName(name)
