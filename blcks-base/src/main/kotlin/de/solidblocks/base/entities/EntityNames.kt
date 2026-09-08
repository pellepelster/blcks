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

        /**
         * The same rule as [requireValid], as an answer rather than as a throw. For an endpoint
         * that takes a name verbatim and has to report a bad one itself - as invalid input, or as
         * the 404 a name nothing could be stored under deserves.
         */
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

/** The artifact type's name, e.g. `application-jar` - what the `artifacts.name` column holds. */
class ArtifactName(
    name: String,
) : EntityName(name)

/** The name of the service the takeout exports; a takeout is never named by a person. */
class TakeoutName(
    name: String,
) : EntityName(name)

/**
 * What a machine is called in the device list. The CLI proposes the login and the host it runs on,
 * which is what makes one device recognisable among a tenant's others, but a person may rename it.
 */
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
        // RFC 1035/1123 domain name syntax: labels of 1-63 lowercase letters, digits and
        // hyphens (no leading/trailing hyphen), at least two labels, 253 chars total. The
        // last label is deliberately not checked against a TLD list. A strict subset of
        // [EntityName.VALID_NAME], so the base-class validation always passes too.
        val VALID_DOMAIN =
            Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")

        fun requireValidDomain(name: String) =
            require(VALID_DOMAIN.matches(name)) {
                "invalid domain name '$name': must be a fully qualified domain name of lowercase letters, digits and hyphens, e.g. 'example.com'"
            }
    }
}
