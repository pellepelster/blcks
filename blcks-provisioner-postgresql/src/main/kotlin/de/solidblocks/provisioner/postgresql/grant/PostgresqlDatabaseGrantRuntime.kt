package de.solidblocks.provisioner.postgresql.grant

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class PostgresqlDatabaseGrantRuntime(
    val user: String,
    val database: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
) : BaseInfrastructureResourceRuntime()
