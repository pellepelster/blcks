package de.solidblocks.provisioner.postgresql.user

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.unknown
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.provisioner.postgresql.BasePostgresqlProvisioner
import de.solidblocks.provisioner.postgresql.PostgresqlConnections
import org.postgresql.util.PSQLException
import org.springframework.stereotype.Component
import java.sql.Connection

@Component
class PostgresqlUserProvisioner(
    connections: PostgresqlConnections,
) : BasePostgresqlProvisioner(connections),
    ResourceLookupProvider<PostgresqlUserLookup, PostgresqlUserRuntime>,
    ResourceProvisioner<PostgresqlUser, PostgresqlUserRuntime, PostgresqlUserLookup> {
    /**
     * Whether the role is there, and whether its password is still the configured one. The
     * password cannot be read back - postgres keeps only its hash - so the only way to ask is to
     * log in with it, and the one answer that means "changed" is `28P01`, invalid password.
     * Anything else the cluster says is a cluster that cannot be diffed rather than a role that
     * needs work.
     */
    override suspend fun diff(
        resource: PostgresqlUser,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val existing =
            when (val result = lookupInternal(resource.asLookup(), context)) {
                is Error<PostgresqlUserRuntime?> -> return Success(ResourceDiff(resource, unknown))
                is Success<PostgresqlUserRuntime?> -> result.data
            } ?: return Success(ResourceDiff(resource, missing))

        val password =
            context.lookup(resource.password)
                ?: return Success(ResourceDiff(resource, unknown))

        return Success(
            when (val login = asUser(resource.instance, context, existing.name, password.value) { true }) {
                is Success<Boolean> -> ResourceDiff(resource, up_to_date)
                is Error<Boolean> ->
                    if (login.isInvalidPassword()) {
                        ResourceDiff(resource, has_changes, changes = listOf(ResourceDiffItem("password", changed = true)))
                    } else {
                        ResourceDiff(resource, unknown)
                    }
            },
        )
    }

    /**
     * The role, with its password asserted every time rather than only on create: the password is
     * the one thing about a role that can drift, and re-stating it is what makes a rotated secret
     * take effect on the next apply.
     */
    override suspend fun apply(
        resource: PostgresqlUser,
        context: ProvisionerApplyContext,
    ): Result<PostgresqlUserRuntime> {
        val password =
            context.lookup(resource.password)
                ?: return Error("${resource.password.logText()} not found")

        return awaitSuperUser(resource.instance, context) { connection ->
            connection.createStatement().use { statement ->
                val name = statement.enquoteIdentifier(resource.name, false)
                val secret = statement.enquoteLiteral(password.value)

                if (!connection.hasRole(resource.name)) {
                    statement.execute("CREATE USER $name WITH ENCRYPTED PASSWORD $secret")
                }
                statement.execute("ALTER USER $name WITH ENCRYPTED PASSWORD $secret")
            }

            PostgresqlUserRuntime(resource.name)
        }
    }

    override suspend fun lookup(
        lookup: PostgresqlUserLookup,
        context: ProvisionerLookupContext,
    ): PostgresqlUserRuntime? =
        when (val result = lookupInternal(lookup, context)) {
            is Error<PostgresqlUserRuntime?> -> null
            is Success<PostgresqlUserRuntime?> -> result.data
        }

    private suspend fun lookupInternal(
        lookup: PostgresqlUserLookup,
        context: ProvisionerLookupContext,
    ): Result<PostgresqlUserRuntime?> =
        asSuperUser(lookup.instance, context) { connection ->
            if (connection.hasRole(lookup.name)) PostgresqlUserRuntime(lookup.name) else null
        }

    override val supportedLookupType = PostgresqlUserLookup::class

    override val supportedResourceType = PostgresqlUser::class
}

internal fun Connection.hasRole(name: String) =
    prepareStatement("SELECT 1 FROM pg_roles WHERE rolname = ?").use { statement ->
        statement.setString(1, name)
        statement.executeQuery().use { it.next() }
    }

/** `28P01` is what the server answers a login whose password is not the one it holds. */
private fun Error<*>.isInvalidPassword() =
    generateSequence(cause) {
        it.cause
    }.any { it is PSQLException && it.sqlState == INVALID_PASSWORD }

private const val INVALID_PASSWORD = "28P01"
