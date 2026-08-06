package de.solidblocks.cloud.model.entities

open class EntityName(
    val name: String,
) {
    init {
        requireValid(name)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EntityName

        return name == other.name
    }

    override fun hashCode(): Int = name.hashCode()

    override fun toString() = name

    companion object {
        // Tenant, resource group, environment and resource names appear verbatim in
        // srn:<service>:<tenant>:<resourceGroup>:<environment>:<name> permission strings, so a name
        // containing ':' or '*' could forge wildcard or extra segments (e.g. a tenant named '*'
        // would mint admin). Constrain names to a safe charset and length to keep the srn grammar
        // unambiguous.
        val VALID_NAME = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,254}$")

        fun requireValid(name: String) =
            require(VALID_NAME.matches(name)) {
                "invalid entity name '$name': must match ${VALID_NAME.pattern}"
            }
    }
}

class UserName(
    name: String,
) : EntityName(name)

class TenantName(
    name: String,
) : EntityName(name)

class ServerName(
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

class ServerTypeName(
    name: String,
) : EntityName(name)

class ProviderName(
    name: String,
) : EntityName(name)
