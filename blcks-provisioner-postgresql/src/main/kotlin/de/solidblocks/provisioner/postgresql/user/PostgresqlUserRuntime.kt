package de.solidblocks.provisioner.postgresql.user

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class PostgresqlUserRuntime(
    val name: String,
) : BaseInfrastructureResourceRuntime()
