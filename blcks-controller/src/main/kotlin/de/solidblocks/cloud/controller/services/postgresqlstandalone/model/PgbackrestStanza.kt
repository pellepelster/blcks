package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

data class PgbackrestStanza(
    val name: String,
    val status: PgbackrestStatus,
    val backups: List<PgbackrestBackup>,
)

data class PgbackrestStatus(
    val code: Int,
    val message: String,
    val backupRunning: Boolean,
) {
    val readable get() = code in READABLE_CODES

    companion object {
        private val READABLE_CODES = setOf(0, 1, 2)
    }
}

data class PgbackrestBackup(
    val label: String,
    val type: String,
    val prior: String?,
    val started: Instant,
    val stopped: Instant,
    val error: Boolean,
    val databaseSizeBytes: Long,
    val databaseDeltaBytes: Long,
    val repositorySizeBytes: Long?,
    val repositoryDeltaBytes: Long?,
    val walStart: String?,
    val walStop: String?,
)
