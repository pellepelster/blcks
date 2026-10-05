package de.solidblocks.provisioner.postgresql.database

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.provisioner.postgresql.PostgresqlInstance
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser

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
