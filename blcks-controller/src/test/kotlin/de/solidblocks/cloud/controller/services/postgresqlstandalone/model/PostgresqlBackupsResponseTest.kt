package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * What one environment's entry says, per read outcome and per side of the first-rollout gate.
 *
 * The gate is the point of these: while the first rollout of a deployment runs, the machine has an
 * address and a pinned host key long before pgBackRest is installed, so every read fails and every
 * repository code is one no reader can act on. None of that is a fault of the backups, and the
 * entry has to read as an empty repository rather than as an error.
 */
class PostgresqlBackupsResponseTest {
    private val stanza = "env1_pg1"

    private fun PgbackrestReadResult.response(firstRolloutComplete: Boolean) =
        toBackupsResponse("env-1", "default", "deployment-1", stanza, firstRolloutComplete)

    private fun repository(
        code: Int,
        message: String,
        backups: List<PgbackrestBackup> = emptyList(),
    ) = PgbackrestReadResult.Repository(PgbackrestStanza(stanza, PgbackrestStatus(code, message, false), backups))

    private fun backup(label: String) =
        PgbackrestBackup(
            label = label,
            type = "full",
            prior = null,
            started = Instant.ofEpochSecond(1787968800),
            stopped = Instant.ofEpochSecond(1787968812),
            error = false,
            databaseSizeBytes = 26234880,
            databaseDeltaBytes = 26234880,
            repositorySizeBytes = 3010887,
            repositoryDeltaBytes = 3010887,
            walStart = null,
            walStop = null,
        )

    @Test
    fun `an instance with no machine to ask reads as an empty repository`() {
        listOf(true, false).forEach { firstRolloutComplete ->
            val response = PgbackrestReadResult.NoMachine.response(firstRolloutComplete)

            response.error shouldBe false
            response.status shouldBe null
            response.backups.shouldBeEmpty()
            response.stanza shouldBe stanza
        }
    }

    /** The window this gate is for: ssh or pgbackrest not answering while the roles are applied. */
    @Test
    fun `an instance that did not answer before its first rollout is complete reads as an empty repository`() {
        val response = PgbackrestReadResult.NotAnswered("connection refused").response(firstRolloutComplete = false)

        response.error shouldBe false
        response.status shouldBe null
        response.backups.shouldBeEmpty()
    }

    @Test
    fun `an instance that did not answer after its first rollout is reported`() {
        val response = PgbackrestReadResult.NotAnswered("connection refused").response(firstRolloutComplete = true)

        response.error shouldBe true
        response.status shouldBe null
    }

    /** The reason is the controller's to log: nothing of ssh or pgbackrest is in the answer. */
    @Test
    fun `the reason a read did not answer never leaves the controller`() {
        val response =
            PgbackrestReadResult
                .NotAnswered("'sudo -n -u postgres pgbackrest' exited with 1: command not found")
                .response(firstRolloutComplete = true)

        response.stanza shouldBe stanza
        response.backups.shouldBeEmpty()
        response.status shouldBe null
    }

    /** Code 1 is a stanza `stanza-create` has not made yet, which is a repository that answered. */
    @Test
    fun `a repository that answered is passed on whatever the rollout did`() {
        listOf(true, false).forEach { firstRolloutComplete ->
            val response = repository(1, "missing stanza path").response(firstRolloutComplete)

            val status = response.status!!
            response.error shouldBe false
            status.code shouldBe 1
            status.message shouldBe "missing stanza path"
        }
    }

    @Test
    fun `a repository that cannot be read before the first rollout is complete reads as an empty repository`() {
        val response = repository(99, "unable to load info file").response(firstRolloutComplete = false)

        response.error shouldBe false
        response.status shouldBe null
    }

    @Test
    fun `a repository that cannot be read after the first rollout keeps its code`() {
        val response = repository(99, "unable to load info file").response(firstRolloutComplete = true)

        response.error shouldBe false
        response.status!!.code shouldBe 99
    }

    /** A redeploy reads the repository of the service it replaces, so its backups are shown. */
    @Test
    fun `backups are shown while the first rollout is still running`() {
        val response =
            repository(0, "ok", listOf(backup("20260901-020000F")))
                .response(firstRolloutComplete = false)

        response.error shouldBe false
        response.backups.map { it.label } shouldBe listOf("20260901-020000F")
    }
}
