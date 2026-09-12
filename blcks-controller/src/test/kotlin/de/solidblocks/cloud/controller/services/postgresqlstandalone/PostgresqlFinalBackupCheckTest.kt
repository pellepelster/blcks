package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.cloud.controller.jobs.DeletionDecision.Hold
import de.solidblocks.cloud.controller.jobs.DeletionDecision.Proceed
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestBackup
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestReadResult
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStanza
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * The decision that gates the delete of a postgresql-standalone deployment, as a table: what the
 * server said about the cluster's data, when the delete was requested, and what the repository
 * holds. The ssh around it is not under test here.
 */
class PostgresqlFinalBackupCheckTest {
    private val requestedAt = Instant.parse("2026-09-09T20:00:00Z")

    private fun backup(
        label: String,
        type: String = "full",
        stoppedAt: Instant,
        error: Boolean = false,
    ) = PgbackrestBackup(
        label = label,
        type = type,
        prior = null,
        started = stoppedAt.minusSeconds(30),
        stopped = stoppedAt,
        error = error,
        databaseSizeBytes = 1,
        databaseDeltaBytes = 1,
        repositorySizeBytes = null,
        repositoryDeltaBytes = null,
        walStart = null,
        walStop = null,
    )

    private fun repository(
        vararg backups: PgbackrestBackup,
        code: Int = 0,
        backupRunning: Boolean = false,
    ) = PgbackrestReadResult.Repository(PgbackrestStanza("pg1", PgbackrestStatus(code, "ok", backupRunning), backups.toList()))

    private val beforeRequest = backup("20260909-020000F", stoppedAt = requestedAt.minusSeconds(3600))
    private val finalBackup = backup("20260909-200500F", stoppedAt = requestedAt.plusSeconds(300))

    /** An instance that never got as far as initdb wrote nothing worth a backup, whatever the repository says. */
    @Test
    fun `no cluster data means nothing to hold, whatever the repository says`() {
        PostgresqlFinalBackupCheck.decide(false, requestedAt, PgbackrestReadResult.NoMachine) shouldBe Proceed
        PostgresqlFinalBackupCheck.decide(false, requestedAt, PgbackrestReadResult.NotAnswered("down")) shouldBe Proceed
        PostgresqlFinalBackupCheck.decide(false, requestedAt, repository(code = 1)) shouldBe Proceed
    }

    @Test
    fun `a full backup taken since the request lets the delete go on`() {
        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(beforeRequest, finalBackup)) shouldBe Proceed
        // exactly at the request is since the request
        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(backup("x", stoppedAt = requestedAt))) shouldBe Proceed
    }

    @Test
    fun `only a backup from before the request holds the delete and names what it found`() {
        val hold = PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(beforeRequest)).shouldBeInstanceOf<Hold>()

        hold.reason shouldContain "no full backup taken since"
        hold.reason shouldContain "20260909-020000F"
    }

    /** The final backup is a full one so it stands on its own; an incremental since the request is not it. */
    @Test
    fun `an incremental or a failed backup since the request is not the final backup`() {
        val incremental = backup("20260909-200500I", type = "incr", stoppedAt = requestedAt.plusSeconds(300))
        val failed = backup("20260909-200500F", stoppedAt = requestedAt.plusSeconds(300), error = true)

        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(beforeRequest, incremental)).shouldBeInstanceOf<Hold>()
        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(beforeRequest, failed)).shouldBeInstanceOf<Hold>()
    }

    @Test
    fun `a repository that cannot be read, a running backup or a silent server holds the delete`() {
        PostgresqlFinalBackupCheck
            .decide(true, requestedAt, repository(finalBackup, code = 99))
            .shouldBeInstanceOf<Hold>()
            .reason shouldContain "cannot be read"
        PostgresqlFinalBackupCheck
            .decide(true, requestedAt, repository(finalBackup, backupRunning = true))
            .shouldBeInstanceOf<Hold>()
            .reason shouldContain "still running"
        PostgresqlFinalBackupCheck.decide(true, requestedAt, PgbackrestReadResult.NoMachine).shouldBeInstanceOf<Hold>()
        PostgresqlFinalBackupCheck.decide(true, requestedAt, PgbackrestReadResult.NotAnswered("down")).shouldBeInstanceOf<Hold>()
    }

    /** A stanza that was never created, or holds nothing, over a cluster that is there is data without a backup. */
    @Test
    fun `a stanza without backups over cluster data holds the delete`() {
        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(code = 1)).shouldBeInstanceOf<Hold>()
        PostgresqlFinalBackupCheck.decide(true, requestedAt, repository(code = 2)).shouldBeInstanceOf<Hold>()
    }

    @Test
    fun `the probe runs as root, answers nothing for a missing directory and exits 0 either way`() {
        val command = PostgresqlFinalBackupCheck.clusterPresentCommand("/storage/volume/data/pg/pg1")

        command shouldBe
            "sudo -n sh -c 'if [ -d \"/storage/volume/data/pg/pg1\" ]; then " +
            "find \"/storage/volume/data/pg/pg1\" -mindepth 2 -maxdepth 2 -name PG_VERSION -print -quit; fi'"
    }

    /** The path is built from resource ids, but the shell line is quoted, so a quote in it is refused. */
    @Test
    fun `a directory that would break out of the shell quoting is refused`() {
        shouldThrow<IllegalArgumentException> { PostgresqlFinalBackupCheck.clusterPresentCommand("/a/b'c") }
        shouldThrow<IllegalArgumentException> { PostgresqlFinalBackupCheck.clusterPresentCommand("/a/b\"c") }
    }
}
