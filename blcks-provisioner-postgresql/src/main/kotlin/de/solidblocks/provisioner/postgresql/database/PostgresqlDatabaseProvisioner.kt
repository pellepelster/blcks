package de.solidblocks.provisioner.postgresql.database

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.unknown
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.provisioner.postgresql.BasePostgresqlProvisioner
import de.solidblocks.provisioner.postgresql.PostgresqlConnections
import org.springframework.stereotype.Component
import java.sql.Connection

@Component
class PostgresqlDatabaseProvisioner(
    connections: PostgresqlConnections,
) : BasePostgresqlProvisioner(connections),
    ResourceLookupProvider<PostgresqlDatabaseLookup, PostgresqlDatabaseRuntime>,
    ResourceProvisioner<PostgresqlDatabase, PostgresqlDatabaseRuntime, PostgresqlDatabaseLookup> {
    /**
     * A database is either there or it is not. Its owner is read back and reported in the runtime
     * but never diffed: `ALTER DATABASE ... OWNER TO` moves the database and leaves every object
     * already inside it with the old owner, so an owner that drifted is a migration to be decided
     * on rather than something an apply quietly reconciles.
     */
    override suspend fun diff(
        resource: PostgresqlDatabase,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> =
        Success(
            when (val result = lookupInternal(resource.asLookup(), context)) {
                is Error<PostgresqlDatabaseRuntime?> -> ResourceDiff(resource, unknown)
                is Success<PostgresqlDatabaseRuntime?> ->
                    if (result.data == null) {
                        ResourceDiff(resource, missing)
                    } else {
                        ResourceDiff(resource, up_to_date)
                    }
            },
        )

    override suspend fun apply(
        resource: PostgresqlDatabase,
        context: ProvisionerApplyContext,
    ): Result<PostgresqlDatabaseRuntime> =
        awaitSuperUser(resource.instance, context) { connection ->
            if (connection.database(resource.name) == null) {
                connection.createStatement().use { statement ->
                    statement.execute(
                        "CREATE DATABASE ${statement.enquoteIdentifier(resource.name, false)} " +
                            "WITH OWNER = ${statement.enquoteIdentifier(resource.owner.name, false)}",
                    )
                }
            }

            connection.database(resource.name) ?: throw IllegalStateException("${resource.logText()} was not created")
        }

    override suspend fun lookup(
        lookup: PostgresqlDatabaseLookup,
        context: ProvisionerLookupContext,
    ): PostgresqlDatabaseRuntime? =
        when (val result = lookupInternal(lookup, context)) {
            is Error<PostgresqlDatabaseRuntime?> -> null
            is Success<PostgresqlDatabaseRuntime?> -> result.data
        }

    private suspend fun lookupInternal(
        lookup: PostgresqlDatabaseLookup,
        context: ProvisionerLookupContext,
    ): Result<PostgresqlDatabaseRuntime?> = asSuperUser(lookup.instance, context) { it.database(lookup.name) }

    override val supportedLookupType = PostgresqlDatabaseLookup::class

    override val supportedResourceType = PostgresqlDatabase::class
}

private fun Connection.database(name: String): PostgresqlDatabaseRuntime? =
    prepareStatement(
        "SELECT d.datname, pg_catalog.pg_get_userbyid(d.datdba) AS owner FROM pg_catalog.pg_database d WHERE d.datname = ?",
    ).use { statement ->
        statement.setString(1, name)
        statement.executeQuery().use {
            if (it.next()) PostgresqlDatabaseRuntime(it.getString("datname"), it.getString("owner")) else null
        }
    }
