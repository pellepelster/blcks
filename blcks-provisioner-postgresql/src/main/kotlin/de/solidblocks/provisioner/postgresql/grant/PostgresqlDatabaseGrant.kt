package de.solidblocks.provisioner.postgresql.grant

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.provisioner.postgresql.PostgresqlInstance
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabase
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser

/**
 * What [user] may do in [database]. The three permissions are independent, and [admin] carries
 * [read] and [write] with it - a role that may create tables can read and write them.
 *
 * Both the role and the database are the resources rather than lookups for them, for the reason
 * given on [PostgresqlDatabase]: a lookup binds by type and would find the wrong one.
 */
class PostgresqlDatabaseGrant(
    val user: PostgresqlUser,
    val database: PostgresqlDatabase,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
    val instance: PostgresqlInstance,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<PostgresqlDatabaseGrantRuntime>(
        "${database.name}-${user.name}",
        dependsOn + user + database + instance.server + instance.superUserPassword,
    ) {
    override fun asLookup() = PostgresqlDatabaseGrantLookup(name, user.name, database.name, instance)

    override fun logText() = "postgresql grant for user '${user.name}' on database '${database.name}'"

    override val lookupType = PostgresqlDatabaseGrantLookup::class
}
