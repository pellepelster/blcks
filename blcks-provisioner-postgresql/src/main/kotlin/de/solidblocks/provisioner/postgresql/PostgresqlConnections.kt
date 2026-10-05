package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import java.sql.Connection

interface PostgresqlConnections {
    suspend fun <T> connect(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        user: String,
        password: String,
        database: String,
        block: (Connection) -> T,
    ): Result<T>
}
