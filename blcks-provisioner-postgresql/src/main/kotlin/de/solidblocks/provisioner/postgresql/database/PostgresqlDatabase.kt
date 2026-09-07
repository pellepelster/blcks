package de.solidblocks.provisioner.postgresql.database

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.provisioner.postgresql.PostgresqlInstance
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser

/**
 * A database in [instance], owned by [owner].
 *
 * The owner is the role itself rather than a lookup, and so is the dependency: a resource group
 * resolves a lookup by type and ignores the name, so with several roles in the group a lookup would
 * bind to whichever came first.
 */
class PostgresqlDatabase(
    name: String,
    val owner: PostgresqlUser,
    val instance: PostgresqlInstance,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<PostgresqlDatabaseRuntime>(
        name,
        dependsOn + owner + instance.server + instance.superUserPassword,
    ) {
    override fun asLookup() = PostgresqlDatabaseLookup(name, instance)

    override fun logText() = "postgresql database '$name'"

    override val lookupType = PostgresqlDatabaseLookup::class
}
