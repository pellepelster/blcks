package de.solidblocks.provisioner.postgresql.grant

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
import org.springframework.stereotype.Component
import java.sql.Connection

@Component
class PostgresqlDatabaseGrantProvisioner(
    connections: PostgresqlConnections,
) : BasePostgresqlProvisioner(connections),
    ResourceLookupProvider<PostgresqlDatabaseGrantLookup, PostgresqlDatabaseGrantRuntime>,
    ResourceProvisioner<PostgresqlDatabaseGrant, PostgresqlDatabaseGrantRuntime, PostgresqlDatabaseGrantLookup> {
    /** Admin implies full read and write access, so that is what the applied grant is compared against. */
    override suspend fun diff(
        resource: PostgresqlDatabaseGrant,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val existing =
            when (val result = lookupInternal(resource.asLookup(), context)) {
                is Error<PostgresqlDatabaseGrantRuntime?> -> return Success(ResourceDiff(resource, unknown))
                is Success<PostgresqlDatabaseGrantRuntime?> -> result.data
            } ?: return Success(ResourceDiff(resource, missing))

        val changes =
            listOfNotNull(
                changed("admin", resource.admin, existing.admin),
                changed("read", resource.read || resource.admin, existing.read),
                changed("write", resource.write || resource.admin, existing.write),
            )

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(resource, has_changes, changes = changes)
            },
        )
    }

    /**
     * Resets every privilege the role holds and grants back the configured ones, so a permission
     * that was taken out of the configuration is really taken away rather than left behind.
     *
     * Each set is granted twice over: once on what is in the database now, and once as a default
     * privilege of the owner, which is what covers the tables the owner creates afterwards.
     */
    override suspend fun apply(
        resource: PostgresqlDatabaseGrant,
        context: ProvisionerApplyContext,
    ): Result<PostgresqlDatabaseGrantRuntime> {
        val applied =
            awaitSuperUser(resource.instance, context, resource.database.name) { connection ->
                connection.createStatement().use { statement ->
                    val user = statement.enquoteIdentifier(resource.user.name, false)
                    val database = statement.enquoteIdentifier(resource.database.name, false)
                    val owner = statement.enquoteIdentifier(resource.database.owner.name, false)

                    statement.execute(
                        "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public REVOKE ALL PRIVILEGES ON TABLES FROM $user",
                    )
                    statement.execute(
                        "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public REVOKE ALL PRIVILEGES ON SEQUENCES FROM $user",
                    )
                    statement.execute("REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM $user")
                    statement.execute("REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM $user")
                    statement.execute("REVOKE ALL PRIVILEGES ON SCHEMA public FROM $user")
                    statement.execute("REVOKE ALL PRIVILEGES ON DATABASE $database FROM $user")

                    statement.execute("GRANT CONNECT ON DATABASE $database TO $user")

                    if (resource.admin) {
                        statement.execute("GRANT ALL PRIVILEGES ON DATABASE $database TO $user")
                        statement.execute("GRANT ALL PRIVILEGES ON SCHEMA public TO $user")
                        statement.execute("GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO $user")
                        statement.execute("GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO $user")
                        statement.execute(
                            "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT ALL PRIVILEGES ON TABLES TO $user",
                        )
                        statement.execute(
                            "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT ALL PRIVILEGES ON SEQUENCES TO $user",
                        )
                    }

                    if (resource.read) {
                        statement.execute("GRANT USAGE ON SCHEMA public TO $user")
                        statement.execute("GRANT SELECT ON ALL TABLES IN SCHEMA public TO $user")
                        statement.execute("GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO $user")
                        statement.execute("ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT SELECT ON TABLES TO $user")
                        statement.execute("ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT SELECT ON SEQUENCES TO $user")
                    }

                    if (resource.write) {
                        statement.execute("GRANT USAGE ON SCHEMA public TO $user")
                        statement.execute("GRANT INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO $user")
                        statement.execute("GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO $user")
                        statement.execute(
                            "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT INSERT, UPDATE, DELETE ON TABLES TO $user",
                        )
                        statement.execute(
                            "ALTER DEFAULT PRIVILEGES FOR ROLE $owner IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO $user",
                        )
                    }
                }

                connection.grant(resource.user.name, resource.database.name)
            }

        return when (applied) {
            is Error<PostgresqlDatabaseGrantRuntime?> -> Error(applied.error, applied.cause)
            is Success<PostgresqlDatabaseGrantRuntime?> ->
                applied.data?.let { Success(it) } ?: Error("${resource.logText()} was not applied")
        }
    }

    override suspend fun lookup(
        lookup: PostgresqlDatabaseGrantLookup,
        context: ProvisionerLookupContext,
    ): PostgresqlDatabaseGrantRuntime? =
        when (val result = lookupInternal(lookup, context)) {
            is Error<PostgresqlDatabaseGrantRuntime?> -> null
            is Success<PostgresqlDatabaseGrantRuntime?> -> result.data
        }

    private suspend fun lookupInternal(
        lookup: PostgresqlDatabaseGrantLookup,
        context: ProvisionerLookupContext,
    ): Result<PostgresqlDatabaseGrantRuntime?> =
        asSuperUser(lookup.instance, context, lookup.database) { it.grant(lookup.user, lookup.database) }

    override val supportedLookupType = PostgresqlDatabaseGrantLookup::class

    override val supportedResourceType = PostgresqlDatabaseGrant::class
}

private fun changed(
    name: String,
    expected: Boolean,
    actual: Boolean,
) = if (expected == actual) {
    null
} else {
    ResourceDiffItem(name, changed = true, expectedValue = expected, actualValue = actual)
}

/**
 * What the role is granted in the database this connection is on, or null when it has no grant
 * at all - which is a role that does not exist, or one that was never given `CONNECT`.
 *
 * Only privileges granted to the role by name are read. The `has_*_privilege` functions would
 * also report what the role inherits through `PUBLIC`, and a flag that is true for a grant nobody
 * made would never converge with what the configuration asks for.
 */
private fun Connection.grant(
    user: String,
    database: String,
): PostgresqlDatabaseGrantRuntime? {
    val roleExists =
        prepareStatement("SELECT 1 FROM pg_roles WHERE rolname = ?").use { statement ->
            statement.setString(1, user)
            statement.executeQuery().use { it.next() }
        }

    if (!roleExists) {
        return null
    }

    return prepareStatement(
        """
        SELECT
            EXISTS (SELECT 1 FROM pg_database d, aclexplode(d.datacl) a WHERE d.datname = current_database() AND a.grantee = ?::regrole AND a.privilege_type = 'CONNECT') AS "applied",
            has_database_privilege(?, current_database(), 'CREATE') AS "admin",
            EXISTS (SELECT 1 FROM pg_default_acl d, aclexplode(d.defaclacl) a WHERE d.defaclnamespace = 'public'::regnamespace AND d.defaclobjtype = 'r' AND a.grantee = ?::regrole AND a.privilege_type = 'SELECT') AS "read",
            EXISTS (SELECT 1 FROM pg_default_acl d, aclexplode(d.defaclacl) a WHERE d.defaclnamespace = 'public'::regnamespace AND d.defaclobjtype = 'r' AND a.grantee = ?::regrole AND a.privilege_type = 'INSERT') AS "write"
        """.trimIndent(),
    ).use { statement ->
        (1..4).forEach { statement.setString(it, user) }
        statement.executeQuery().use {
            it.next()
            if (!it.getBoolean("applied")) {
                null
            } else {
                PostgresqlDatabaseGrantRuntime(
                    user,
                    database,
                    it.getBoolean("admin"),
                    it.getBoolean("read"),
                    it.getBoolean("write"),
                )
            }
        }
    }
}
