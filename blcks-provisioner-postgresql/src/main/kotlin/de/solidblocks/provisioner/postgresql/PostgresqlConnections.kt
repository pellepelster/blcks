package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import java.sql.Connection

/**
 * How a provisioner reaches the cluster it works on. An interface rather than the connecting code
 * itself, so the provisioners can be driven against a database that needs no machine in front of
 * it - the same seam `AwsAccessKeySink` gives the aws
 * provisioners.
 *
 * The connection lives only for [block]: an implementation closes it, and the tunnel it was
 * carried through, before returning.
 */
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
