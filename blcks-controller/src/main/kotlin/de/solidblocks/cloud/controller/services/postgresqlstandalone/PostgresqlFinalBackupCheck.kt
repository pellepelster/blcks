package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.DeletionDecision
import de.solidblocks.cloud.controller.jobs.DeletionDecision.Hold
import de.solidblocks.cloud.controller.jobs.DeletionDecision.Proceed
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestReadResult
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

@Component
class PostgresqlFinalBackupCheck(
    private val serverService: ServerService,
    private val pgbackrestInfo: PgbackrestInfo,
) {
    private val logger = KotlinLogging.logger {}

    fun decide(deployment: DeploymentEntity): DeletionDecision {
        val server = deployment.server ?: return Proceed
        val requestedAt =
            deployment.deletionRequested
                ?: return Hold("no delete was requested for it, so there is no final backup to look for")

        val view =
            serverService.get(server.id, adminPermissions())
                ?: return Hold("it references ${server.logText()}, which is not there, so its final backup cannot be confirmed")
        val access =
            serverService.sshAccess(view.server)
                ?: return Hold("${server.logText()} cannot be reached over ssh to confirm its final backup")

        val clusterPresent =
            try {
                SSHClient(
                    access.host,
                    SSHKeyUtils.loadKey(access.privateKey),
                    HostVerification.Pinned(access.hostPublicKey),
                    username = access.user,
                ).use { ssh ->
                    val command = clusterPresentCommand(instanceDir(deployment))
                    val result = ssh.command(command, PROBE_TIMEOUT)
                    if (result.exitCode != 0) {
                        error("'$command' exited with ${result.exitCode}: ${result.stdErr.trim()}")
                    }
                    result.stdOut.isNotBlank()
                }
            } catch (e: Exception) {
                logger.warn(e) { "${deployment.logText()} could not be asked whether its cluster's data is there" }
                return Hold("${server.logText()} did not answer whether the cluster's data is there")
            }

        return decide(clusterPresent, requestedAt, pgbackrestInfo.readNow(deployment))
    }

    companion object {
        val PROBE_TIMEOUT = 30.seconds

        fun instanceDir(deployment: DeploymentEntity): String =
            "${ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY)}/" +
                ModelConstants.postgresInstanceResourceName(deployment)

        fun clusterPresentCommand(instanceDir: String): String {
            require('"' !in instanceDir && '\'' !in instanceDir && '\n' !in instanceDir) {
                "the instance directory must not carry a quote or a line break, got '$instanceDir'"
            }
            val find = "find \"$instanceDir\" -mindepth 2 -maxdepth 2 -name PG_VERSION -print -quit"
            return "sudo -n sh -c 'if [ -d \"$instanceDir\" ]; then $find; fi'"
        }

        fun decide(
            clusterPresent: Boolean,
            requestedAt: Instant,
            repository: PgbackrestReadResult,
        ): DeletionDecision {
            if (!clusterPresent) {
                return Proceed
            }

            return when (repository) {
                is PgbackrestReadResult.NoMachine ->
                    Hold("its cluster's data is there, but its server cannot be asked for the final backup")

                is PgbackrestReadResult.NotAnswered ->
                    Hold("its cluster's data is there, but its server did not answer for the final backup")

                is PgbackrestReadResult.Repository -> {
                    val stanza = repository.stanza
                    val final =
                        stanza.backups.filter { it.type == FULL && !it.error && !it.stopped.isBefore(requestedAt) }

                    when {
                        !stanza.status.readable ->
                            Hold("its cluster's data is there, but the backup repository cannot be read (code ${stanza.status.code})")

                        stanza.status.backupRunning ->
                            Hold("a backup of its cluster is still running")

                        final.isEmpty() ->
                            Hold(
                                "its cluster's data is there, but the repository holds no full backup taken since the delete " +
                                    "was requested at $requestedAt (${stanza.backups.size} backup(s)" +
                                    (stanza.backups.lastOrNull()?.let { ", newest '${it.label}' stopped at ${it.stopped}" } ?: "") +
                                    ")",
                            )

                        else -> Proceed
                    }
                }
            }
        }

        private const val FULL = "full"
    }
}
