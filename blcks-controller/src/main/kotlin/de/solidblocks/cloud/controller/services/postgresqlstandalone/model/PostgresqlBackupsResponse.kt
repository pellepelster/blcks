package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import java.time.Instant

data class PostgresqlBackupsResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    val stanza: String,
    val recoveryWindowDays: Int,
    val status: PostgresqlBackupStatusResponse?,
    val backupCount: Int,
    val error: Boolean,
)

data class PostgresqlBackupStatusResponse(
    val code: Int,
    val message: String,
    val backupRunning: Boolean,
)

data class PostgresqlBackupResponse(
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
