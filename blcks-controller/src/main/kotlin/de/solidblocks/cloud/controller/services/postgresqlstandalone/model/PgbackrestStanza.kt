package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

/**
 * What pgBackRest says about the repository of one instance. This is read from the server, it is
 * not kept in the model - the repository is what holds the backups, and only the repository knows
 * what is in it.
 *
 * A backup is not a takeout: pgBackRest makes the backups on a timer on the server, and a restore
 * reads them there. A takeout is the archive that a tenant asks for and downloads.
 */
data class PgbackrestStanza(
    /** The stanza, which is the id of the instance on its server. */
    val name: String,
    val status: PgbackrestStatus,
    /** The backups the repository holds, oldest first. Empty while the stanza holds none. */
    val backups: List<PgbackrestBackup>,
)

/**
 * The state of the repository. Code 0 is ok, 1 is a stanza that was not created yet, 2 is a stanza
 * with no backup, and 99 is a repository that cannot be read. pgBackRest gives the message that
 * goes with the code.
 */
data class PgbackrestStatus(
    val code: Int,
    val message: String,
    /** True while a backup of this stanza runs. A backup holds a lock, and the lock is reported. */
    val backupRunning: Boolean,
)

/** One backup in the repository. */
data class PgbackrestBackup(
    /** The name pgBackRest gives the backup, for example `20260902-020000F`. */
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
