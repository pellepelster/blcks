package de.solidblocks.provisioner.postgresql.grant

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.provisioner.postgresql.PostgresqlInstance

class PostgresqlDatabaseGrantLookup(
    name: String,
    val user: String,
    val database: String,
    val instance: PostgresqlInstance,
) : BaseResourceLookup<PostgresqlDatabaseGrantRuntime>(name, emptySet()) {
    override fun logText() = "postgresql grant for user '$user' on database '$database'"
}
