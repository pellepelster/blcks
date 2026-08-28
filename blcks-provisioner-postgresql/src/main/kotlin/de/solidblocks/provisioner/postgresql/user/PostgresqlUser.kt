package de.solidblocks.provisioner.postgresql.user

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.postgresql.PostgresqlInstance

/**
 * A login role in [instance], with [password] as its password. The password is a dependency
 * rather than only a field: it has to exist before the role can be created with it.
 */
class PostgresqlUser(
    name: String,
    val password: SecretLookup<*>,
    val instance: PostgresqlInstance,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<PostgresqlUserRuntime>(
        name,
        dependsOn + instance.server + password + instance.superUserPassword,
    ) {
    override fun asLookup() = PostgresqlUserLookup(name, instance)

    override fun logText() = "postgresql user '$name'"

    override val lookupType = PostgresqlUserLookup::class
}
