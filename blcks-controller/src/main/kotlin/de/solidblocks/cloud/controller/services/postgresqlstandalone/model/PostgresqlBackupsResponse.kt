package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

/**
 * What the pgBackRest repository of one environment's instance holds. One entry per environment
 * the service runs in, because each environment runs a cluster of its own with a stanza and a
 * repository of its own.
 *
 * The repository is read on the server when the request is made, so an instance that cannot be
 * reached does not fail the entries of the other environments: [error] says that one could not be
 * asked, and [status] and [backups] are then empty.
 */
data class PostgresqlBackupsResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /** The stanza pgBackRest keeps the backups of this instance under. */
    val stanza: String,
    /**
     * Null when the instance could not be asked, and also while it has no machine to ask yet -
     * [error] tells the two apart. A rollout that has not finished is not a fault, and reads the
     * way an empty repository reads.
     */
    val status: PostgresqlBackupStatusResponse?,
    /** The backups the repository holds, newest first. */
    val backups: List<PostgresqlBackupResponse>,
    /**
     * True when the instance could not be asked at all. Deliberately a flag and not a message:
     * what went wrong is a machine's ssh failure or pgBackRest's own words about the repository,
     * neither of which a tenant can act on and neither of which belongs on their screen. The
     * controller logs it (see `PgbackrestInfo`), and the console says that the backups could not
     * be read.
     */
    val error: Boolean,
)

/**
 * The state of the repository as pgBackRest reports it. Code 0 is ok, 1 is a stanza that was not
 * created yet, 2 is a stanza with no backup, and anything else is a repository that cannot be
 * read - 99 when pgBackRest could not reach it at all.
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

/** The backups newest first, which is the order a reader of a list of backups looks in. */
fun PgbackrestStanza.toBackupsResponse(
    environmentId: String,
    environmentName: String,
    deployment: String,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = name,
    status = PostgresqlBackupStatusResponse(status.code, status.message, status.backupRunning),
    backups =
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
            },
    error = false,
)

/** An instance that could not be asked, so the reader is told which environment is missing. */
fun unreachableBackups(
    environmentId: String,
    environmentName: String,
    deployment: String,
    stanza: String,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = stanza,
    status = null,
    backups = emptyList(),
    error = true,
)

/**
 * An instance whose rollout has not got as far as a machine to ask, so there is nothing to read
 * yet and nothing wrong either. Reads the way an empty repository reads.
 */
fun pendingBackups(
    environmentId: String,
    environmentName: String,
    deployment: String,
    stanza: String,
) = PostgresqlBackupsResponse(
    environmentId = environmentId,
    environmentName = environmentName,
    deployment = deployment,
    stanza = stanza,
    status = null,
    backups = emptyList(),
    error = false,
)
