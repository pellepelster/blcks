package de.solidblocks.cloud.controller.services.postgresqlstandalone

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * The output of `pgbackrest --output=json info`, as the servers of this service type answer it.
 * The examples are shortened, but every field this reader takes is in them.
 */
class PgbackrestInfoTest {
    private val stanza = "env1_pg1"

    @Test
    fun `reads the backups of a stanza`() {
        val info = PgbackrestInfo.parse(POPULATED, stanza)

        info.name shouldBe stanza
        info.status.code shouldBe 0
        info.status.message shouldBe "ok"
        info.status.backupRunning shouldBe false

        info.backups.map { it.label } shouldBe listOf("20260901-020000F", "20260901-023000F_20260901-030000I")

        val full = info.backups.first()
        full.type shouldBe "full"
        full.prior shouldBe null
        full.started shouldBe Instant.ofEpochSecond(1787968800)
        full.stopped shouldBe Instant.ofEpochSecond(1787968812)
        full.error shouldBe false
        full.databaseSizeBytes shouldBe 26234880
        full.databaseDeltaBytes shouldBe 26234880
        full.repositorySizeBytes shouldBe 3010887
        full.repositoryDeltaBytes shouldBe 3010887
        full.walStart shouldBe "000000010000000000000002"
        full.walStop shouldBe "000000010000000000000002"

        val incremental = info.backups.last()
        incremental.type shouldBe "incr"
        incremental.prior shouldBe "20260901-020000F"
        incremental.databaseDeltaBytes shouldBe 8192
    }

    /** A backup that is running holds a lock, and that is what tells a reader it is running. */
    @Test
    fun `reports a backup that is running`() {
        PgbackrestInfo.parse(RUNNING, stanza).status.backupRunning shouldBe true
    }

    /** Code 1: the stanza was never created, so there is nothing to list yet. */
    @Test
    fun `reads a stanza that holds no backup`() {
        val info = PgbackrestInfo.parse(EMPTY_STANZA, stanza)

        info.status.code shouldBe 1
        info.status.message shouldBe "missing stanza path"
        info.backups.shouldBeEmpty()
    }

    /** An answer that names no stanza reads as the code of a repository that cannot be read. */
    @Test
    fun `an empty answer reads as an unreadable repository`() {
        listOf("[]", "", "[{\"name\": \"another_stanza\", \"status\": {\"code\": 0}}]").forEach { json ->
            val info = PgbackrestInfo.parse(json, stanza)

            info.name shouldBe stanza
            info.status.code shouldBe PgbackrestInfo.MISSING_CODE
            info.backups.shouldBeEmpty()
        }
    }

    /** pgBackRest grows fields between its versions, and it leaves some of them out. */
    @Test
    fun `a backup that leaves fields out is still read`() {
        val info = PgbackrestInfo.parse(SPARSE, stanza)

        val backup = info.backups.single()
        backup.label shouldBe "20260901-020000F"
        backup.repositorySizeBytes shouldBe null
        backup.repositoryDeltaBytes shouldBe null
        backup.walStart shouldBe null
        backup.walStop shouldBe null
        backup.prior shouldBe null
        backup.error shouldBe false
    }

    @Test
    fun `the command names the stanza and runs as the postgres user`() {
        PgbackrestInfo.infoCommand(stanza) shouldBe
            "sudo -n -u postgres pgbackrest --stanza=env1_pg1 --output=json info"
    }

    companion object {
        private val POPULATED =
            """
            [
              {
                "archive": [{"database": {"id": 1, "repo-key": 1}, "id": "18-1",
                             "max": "000000010000000000000004", "min": "000000010000000000000002"}],
                "backup": [
                  {
                    "archive": {"start": "000000010000000000000002", "stop": "000000010000000000000002"},
                    "backrest": {"format": 5, "version": "2.54.2"},
                    "database": {"id": 1, "repo-key": 1},
                    "error": false,
                    "info": {"delta": 26234880, "repository": {"delta": 3010887, "size": 3010887}, "size": 26234880},
                    "label": "20260901-020000F",
                    "timestamp": {"start": 1787968800, "stop": 1787968812},
                    "type": "full"
                  },
                  {
                    "archive": {"start": "000000010000000000000004", "stop": "000000010000000000000004"},
                    "backrest": {"format": 5, "version": "2.54.2"},
                    "database": {"id": 1, "repo-key": 1},
                    "error": false,
                    "info": {"delta": 8192, "repository": {"delta": 1148, "size": 3011035}, "size": 26243072},
                    "label": "20260901-023000F_20260901-030000I",
                    "prior": "20260901-020000F",
                    "reference": ["20260901-020000F"],
                    "timestamp": {"start": 1787972400, "stop": 1787972403},
                    "type": "incr"
                  }
                ],
                "cipher": "aes-256-cbc",
                "db": [{"id": 1, "repo-key": 1, "system-id": 7412345678901234567, "version": "18"}],
                "name": "env1_pg1",
                "repo": [{"cipher": "aes-256-cbc", "key": 1, "status": {"code": 0, "message": null}}],
                "status": {"code": 0, "lock": {"backup": {"held": false}}, "message": "ok"}
              }
            ]
            """.trimIndent()

        private val RUNNING =
            """
            [
              {
                "backup": [],
                "name": "env1_pg1",
                "status": {"code": 0, "lock": {"backup": {"held": true}}, "message": "ok"}
              }
            ]
            """.trimIndent()

        private val EMPTY_STANZA =
            """
            [
              {
                "archive": [],
                "backup": [],
                "name": "env1_pg1",
                "status": {"code": 1, "lock": {"backup": {"held": false}}, "message": "missing stanza path"}
              }
            ]
            """.trimIndent()

        private val SPARSE =
            """
            [
              {
                "backup": [
                  {
                    "archive": {"start": null, "stop": null},
                    "info": {"delta": 26234880, "size": 26234880},
                    "label": "20260901-020000F",
                    "timestamp": {"start": 1787968800, "stop": 1787968812},
                    "type": "full"
                  }
                ],
                "name": "env1_pg1",
                "status": {"code": 0, "message": "ok"}
              }
            ]
            """.trimIndent()
    }
}
