package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretRuntime
import java.sql.Connection
import java.sql.DriverManager
import kotlin.reflect.KClass

/** Unwraps a provisioner diff in tests, failing loudly if the diff returned an error. */
fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

/**
 * Connects straight to the cluster the test started. What the ssh implementation carries through
 * a tunnel arrives here on a port that is already open, so a test needs neither a machine nor a
 * key - and the resources under test are the same ones either way.
 */
class DirectPostgresqlConnections(
    private val host: String,
    private val port: Int,
) : PostgresqlConnections {
    override suspend fun <T> connect(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        user: String,
        password: String,
        database: String,
        block: (Connection) -> T,
    ): Result<T> =
        try {
            DriverManager.getConnection("jdbc:postgresql://$host:$port/$database", user, password).use {
                Success(block(it))
            }
        } catch (e: Exception) {
            Error(e.message ?: "could not connect to database '$database' as '$user'", e)
        }
}

/** Stands in for the controller's secret store, answering the passwords the test set up. */
class FakeSecretLookupProvider(
    private val secrets: Map<String, String>,
) : ResourceLookupProvider<SecretLookup<*>, SecretRuntime> {
    override suspend fun lookup(
        lookup: SecretLookup<*>,
        context: ProvisionerLookupContext,
    ): SecretRuntime? = secrets[lookup.name]?.let { SecretRuntime(it) }

    override val supportedLookupType: KClass<*> = SecretLookup::class
}
