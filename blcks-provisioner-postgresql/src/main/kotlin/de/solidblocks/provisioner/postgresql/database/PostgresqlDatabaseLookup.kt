package de.solidblocks.provisioner.postgresql.database

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.provisioner.postgresql.PostgresqlInstance

class PostgresqlDatabaseLookup(
    name: String,
    val instance: PostgresqlInstance,
) : BaseResourceLookup<PostgresqlDatabaseRuntime>(name, emptySet()) {
    override fun logText() = "postgresql database '$name'"
}
