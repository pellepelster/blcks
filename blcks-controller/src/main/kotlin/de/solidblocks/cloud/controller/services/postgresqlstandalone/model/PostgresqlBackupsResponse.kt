package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

/**
 * What the pgBackRest repository of one environment's instance holds, one entry per environment the
 * service runs in, because each runs a cluster with a stanza and repository of its own.
 *
 * The repository is read on the server when the request is made, so an instance that cannot be
 * reached does not fail the other environments: [error] says it could not be asked, and [status]
 * is then null and [backupCount] zero.
 */
data class PostgresqlBackupsResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /** The stanza pgBackRest keeps the backups of this instance under. */
    val stanza: String,
    /**
     * How far back a restore may reach, in days, as the service is configured.
     *
     * What the instance is asked to keep, never what it already holds: a repository reaches its
     * window one full backup at a time, so a young instance holds a smaller span than this. A
     * reader that shows both has to say which is which.
     */
    val recoveryWindowDays: Int,
    /**
     * Null when the instance could not be asked, and while the first rollout of the deployment is
     * not complete; [error] tells the two apart. No status and no error therefore means exactly
     * one thing: the instance is still being deployed, which is not a fault and reads the way an
     * empty repository reads.
     */
    val status: PostgresqlBackupStatusResponse?,
    /**
     * How many backups the repository holds. The backups themselves are their own page, because a
     * daily full backup with hourly incrementals leaves hundreds of them in a recovery window;
     * `listPostgresqlStandaloneEnvironmentBackups` answers them.
     */
    val backupCount: Int,
    /**
     * True when the instance could not be asked at all. A flag and not a message: what went wrong
     * is an ssh failure or pgBackRest's own words, neither of which a tenant can act on. The
     * controller logs it (see `PgbackrestInfo`), and the console says the backups could not be read.
     */
    val error: Boolean,
)

/**
 * The state of the repository as pgBackRest reports it: 0 is ok, 1 is a stanza not created yet, 2
 * is a stanza with no backup, and anything else is a repository that cannot be read, 99 when
 * pgBackRest could not reach it.
 */
data class PostgresqlBackupStatusResponse(
    val code: Int,
    /**
     * pgBackRest's own wording for [code]. A label for a reader that knows pgBackRest, never the
     * console's way of saying something is wrong - see [PostgresqlBackupsResponse.error].
     */
    val message: String,
    /** True while a backup of this instance runs. */
    val backupRunning: Boolean,
)

/** One backup in the repository. */
data class PostgresqlBackupResponse(
    val label: String,
    /** `full`, `diff` or `incr`. */
    val type: String,
    /** The backup this one continues; null for a full backup. */
    val prior: String?,
    val started: Instant,
    val stopped: Instant,
    /** True when pgBackRest found an error in the backup. */
    val error: Boolean,
    /** The size of the cluster at the time of the backup. */
    val databaseSizeBytes: Long,
    /** What of that size this backup had to read. */
    val databaseDeltaBytes: Long,
    /** What the backup occupies in the repository, compressed; null when pgBackRest does not give it. */
    val repositorySizeBytes: Long?,
    /** What this backup added to the repository; null when pgBackRest does not give it. */
    val repositoryDeltaBytes: Long?,
    /** The first WAL segment the backup needs to recover. */
    val walStart: String?,
    /** The last WAL segment the backup needs to recover. */
    val walStop: String?,
)

/**
 * The entry for one environment, as the reader of the console is told it.
 *
 * [firstRolloutComplete] is the gate: until the first rollout of the deployment is complete, the
 * answer says there is nothing yet and never that something is wrong. The machine has an address
 * and a pinned host key from the moment the server is created, so every read before the roles are
 * applied fails, and a repository the rollout has not created yet reports a code no reader can act
 * on. Neither is a fault of the backups. `DeploymentHealthCheckJob` skips its fires on the same gate,
 * for the same reason.
 *
 * After the first rollout an instance that cannot be asked, and a repository pgBackRest cannot
 * read, are both reported.
 */
fun PgbackrestReadResult.toBackupsResponse(
    environmentId: String,
    environmentName: String,
    deployment: String,
    stanza: String,
    recoveryWindowDays: Int,
    firstRolloutComplete: Boolean,
): PostgresqlBackupsResponse =
    when (this) {
        PgbackrestReadResult.NoMachine ->
            pendingBackups(environmentId, environmentName, deployment, stanza, recoveryWindowDays)

        is PgbackrestReadResult.NotAnswered ->
            if (firstRolloutComplete) {
                unreachableBackups(environmentId, environmentName, deployment, stanza, recoveryWindowDays)
            } else {
                pendingBackups(environmentId, environmentName, deployment, stanza, recoveryWindowDays)
            }

        is PgbackrestReadResult.Repository ->
            if (firstRolloutComplete || this.stanza.status.readable) {
                this.stanza.toBackupsResponse(environmentId, environmentName, deployment, recoveryWindowDays)
            } else {
                pendingBackups(environmentId, environmentName, deployment, stanza, recoveryWindowDays)
            }
    }

/** The entry of one environment, without the backups themselves; [backupsNewestFirst] answers those. */
fun PgbackrestStanza.toBackupsResponse(
    environmentId: String,
    environmentName: String,
    deployment: String,
    recoveryWindowDays: Int,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = name,
    recoveryWindowDays = recoveryWindowDays,
    status = PostgresqlBackupStatusResponse(status.code, status.message, status.backupRunning),
    backupCount = backups.size,
    error = false,
)

/** The backups newest first, which is the order a reader of a list of backups looks in. */
fun PgbackrestStanza.backupsNewestFirst(): List<PostgresqlBackupResponse> =
    backups
        .sortedByDescending { it.started }
        .map {
            PostgresqlBackupResponse(
                label = it.label,
                type = it.type,
                prior = it.prior,
                started = it.started,
                stopped = it.stopped,
                error = it.error,
                databaseSizeBytes = it.databaseSizeBytes,
                databaseDeltaBytes = it.databaseDeltaBytes,
                repositorySizeBytes = it.repositorySizeBytes,
                repositoryDeltaBytes = it.repositoryDeltaBytes,
                walStart = it.walStart,
                walStop = it.walStop,
            )
        }

/** An instance that could not be asked, so the reader is told which environment is missing. */
fun unreachableBackups(
    environmentId: String,
    environmentName: String,
    deployment: String,
    stanza: String,
    recoveryWindowDays: Int,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = stanza,
    recoveryWindowDays = recoveryWindowDays,
    status = null,
    backupCount = 0,
    error = true,
)

/**
 * An instance whose first rollout is not complete, so there is nothing to read yet and nothing
 * wrong either. Reads the way an empty repository reads.
 */
fun pendingBackups(
    environmentId: String,
    environmentName: String,
    deployment: String,
    stanza: String,
    recoveryWindowDays: Int,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = stanza,
    recoveryWindowDays = recoveryWindowDays,
    status = null,
    backupCount = 0,
    error = false,
)
