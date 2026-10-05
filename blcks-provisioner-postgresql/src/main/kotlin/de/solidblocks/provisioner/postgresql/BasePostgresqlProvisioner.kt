package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.provisioner.postgresql.PostgresqlInstance.Companion.MAINTENANCE_DATABASE
import de.solidblocks.provisioner.postgresql.utils.WaitConfig
import de.solidblocks.provisioner.postgresql.utils.waitForResult
import io.github.oshai.kotlinlogging.KotlinLogging
import java.sql.Connection

abstract class BasePostgresqlProvisioner(
    private val connections: PostgresqlConnections,
) {
    private val logger = KotlinLogging.logger {}

    protected suspend fun <T> asSuperUser(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        database: String = MAINTENANCE_DATABASE,
        block: (Connection) -> T,
    ): Result<T> {
        val password =
            context.lookup(instance.superUserPassword)
                ?: return Error("${instance.superUserPassword.logText()} not found")

        return connections.connect(instance, context, instance.superUser, password.value, database, block)
    }

    protected suspend fun <T> awaitSuperUser(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        database: String = MAINTENANCE_DATABASE,
        block: (Connection) -> T,
    ): Result<T> {
        val reachable =
            CONNECT_WAIT.waitForResult({ logger.info { "waiting for a superuser connection to ${instance.logText()}" } }) {
                asSuperUser(instance, context, database) { true }
            }

        return when (reachable) {
            is Error<Boolean> -> Error(reachable.error, reachable.cause)
            is Success<Boolean> -> asSuperUser(instance, context, database, block)
        }
    }

    protected suspend fun <T> asUser(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        user: String,
        password: String,
        database: String = MAINTENANCE_DATABASE,
        block: (Connection) -> T,
    ): Result<T> = connections.connect(instance, context, user, password, database, block)

    companion object {
        private val CONNECT_WAIT = WaitConfig()
    }
}
