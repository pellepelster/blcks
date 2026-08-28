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

/**
 * What the three provisioners share: getting a connection as the cluster's superuser, which is
 * the only account any of them works as.
 */
abstract class BasePostgresqlProvisioner(
    private val connections: PostgresqlConnections,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Runs [block] as the superuser. One attempt: a lookup asks what is there now, and an answer
     * of "the cluster is not reachable" is one a diff can act on.
     */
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

    /**
     * The same, once the cluster answers. Applying is what happens right after the role installed
     * the instance, and a cluster still starting is not a resource that failed.
     *
     * Only reaching the cluster is retried, never [block]: a statement that the server refuses is
     * refused for a reason, and retrying it for five minutes would turn a wrong name into a
     * timeout rather than into what the server said about it.
     */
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

    /** Runs [block] as [user], which is how a password is proven to still be the configured one. */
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
