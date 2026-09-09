package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

/**
 * What pgBackRest says about the repository of one instance. Read from the server rather than kept
 * in the model, because only the repository knows what is in it.
 *
 * A backup is not a takeout: pgBackRest makes backups on a timer on the server and a restore reads
 * them there, while a takeout is the archive a tenant asks for and downloads.
 */
data class PgbackrestStanza(
    /** The stanza, which is the id of the instance on its server. */
    val name: String,
    val status: PgbackrestStatus,
    /** The backups the repository holds, oldest first. Empty while the stanza holds none. */
    val backups: List<PgbackrestBackup>,
)

/**
 * The state of the repository: 0 is ok, 1 is a stanza not created yet, 2 is a stanza with no backup,
 * and 99 is a repository that cannot be read. pgBackRest gives the message with the code.
 */
data class PgbackrestStatus(
    val code: Int,
    val message: String,
    /** True while a backup of this stanza runs. A backup holds a lock, and the lock is reported. */
    val backupRunning: Boolean,
) {
    /**
     * Whether a reader can reason about the repository: 0 is ok, 1 is a stanza not created yet and
     * 2 is a stanza with no backup, all three of which are a repository that answered. Anything
     * else is one that cannot be read.
     *
     * The same three codes the `postgres_standalone` role asserts on in `pgbackrest.yml` and the
     * console accepts in `postgresql-standalone-backups.ts`. A change here belongs in all three.
     */
    val readable get() = code in READABLE_CODES

    companion object {
        private val READABLE_CODES = setOf(0, 1, 2)
    }
}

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
