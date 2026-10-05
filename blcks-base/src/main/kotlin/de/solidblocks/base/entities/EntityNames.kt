package de.solidblocks.base.entities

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
        val VALID_NAME = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,254}$")

        fun requireValid(name: String) =
            require(VALID_NAME.matches(name)) {
                "invalid entity name '$name': must match ${VALID_NAME.pattern}"
            }

        fun isValid(name: String) = VALID_NAME.matches(name)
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

class ArtifactName(
    name: String,
) : EntityName(name)

class TakeoutName(
    name: String,
) : EntityName(name)

class ConnectDeviceName(
    name: String,
) : EntityName(name)

class DomainName(
    name: String,
) : EntityName(name) {
    init {
        requireValidDomain(name)
    }

    companion object {
        val VALID_DOMAIN =
            Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")

        fun requireValidDomain(name: String) =
            require(VALID_DOMAIN.matches(name)) {
                "invalid domain name '$name': must be a fully qualified domain name of lowercase letters, digits and hyphens, e.g. 'example.com'"
            }
    }
}
