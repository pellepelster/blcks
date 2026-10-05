package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class PostgresqlBackupsResponseTest {
    private val stanza = "env1_pg1"

    private val recoveryWindowDays = 14

    private fun PgbackrestReadResult.response(firstRolloutComplete: Boolean) =
        toBackupsResponse("env-1", "default", "deployment-1", stanza, recoveryWindowDays, firstRolloutComplete)

    private fun repository(
        code: Int,
        message: String,
        backups: List<PgbackrestBackup> = emptyList(),
    ) = PgbackrestReadResult.Repository(PgbackrestStanza(stanza, PgbackrestStatus(code, message, false), backups))

    private fun backup(
        label: String,
        started: Instant = Instant.ofEpochSecond(1787968800),
    ) = PgbackrestBackup(
        label = label,
        type = "full",
        prior = null,
        started = started,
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
            response.backupCount shouldBe 0
            response.stanza shouldBe stanza
        }
    }

    @Test
    fun `an instance that did not answer before its first rollout is complete reads as an empty repository`() {
        val response = PgbackrestReadResult.NotAnswered("connection refused").response(firstRolloutComplete = false)

        response.error shouldBe false
        response.status shouldBe null
        response.backupCount shouldBe 0
    }

    @Test
    fun `an instance that did not answer after its first rollout is reported`() {
        val response = PgbackrestReadResult.NotAnswered("connection refused").response(firstRolloutComplete = true)

        response.error shouldBe true
        response.status shouldBe null
    }

    @Test
    fun `the reason a read did not answer never leaves the controller`() {
        val response =
            PgbackrestReadResult
                .NotAnswered("'sudo -n -u postgres pgbackrest' exited with 1: command not found")
                .response(firstRolloutComplete = true)

        response.stanza shouldBe stanza
        response.backupCount shouldBe 0
        response.status shouldBe null
    }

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

    @Test
    fun `backups are shown while the first rollout is still running`() {
        val response =
            repository(0, "ok", listOf(backup("20260901-020000F")))
                .response(firstRolloutComplete = false)

        response.error shouldBe false
        response.backupCount shouldBe 1
    }

    @Test
    fun `the page of backups is newest first`() {
        val stanza =
            PgbackrestStanza(
                stanza,
                PgbackrestStatus(0, "ok", false),
                listOf(
                    backup("20260901-020000F", Instant.ofEpochSecond(1787968800)),
                    backup("20260903-020000F", Instant.ofEpochSecond(1788141600)),
                    backup("20260902-020000F", Instant.ofEpochSecond(1788055200)),
                ),
            )

        stanza.backupsNewestFirst().map { it.label } shouldBe
            listOf("20260903-020000F", "20260902-020000F", "20260901-020000F")
    }

    @Test
    fun `every outcome carries the configured recovery window`() {
        val outcomes =
            listOf(
                PgbackrestReadResult.NoMachine,
                PgbackrestReadResult.NotAnswered("connection refused"),
                repository(0, "ok", listOf(backup("20260101-020000F"))),
                repository(99, "unable to read the repository"),
            )

        outcomes.forEach { outcome ->
            listOf(true, false).forEach { firstRolloutComplete ->
                outcome.response(firstRolloutComplete).recoveryWindowDays shouldBe recoveryWindowDays
            }
        }
    }
}
