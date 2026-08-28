package de.solidblocks.provisioner.postgresql.database

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class PostgresqlDatabaseRuntime(
    val name: String,
    val owner: String,
) : BaseInfrastructureResourceRuntime()
