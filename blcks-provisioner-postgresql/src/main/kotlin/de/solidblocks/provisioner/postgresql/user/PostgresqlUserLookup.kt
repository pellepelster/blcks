package de.solidblocks.provisioner.postgresql.user

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.provisioner.postgresql.PostgresqlInstance

class PostgresqlUserLookup(
    name: String,
    val instance: PostgresqlInstance,
) : BaseResourceLookup<PostgresqlUserRuntime>(name, emptySet()) {
    override fun logText() = "postgresql user '$name'"
}
