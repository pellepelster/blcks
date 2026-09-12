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

/**
 * Whether a postgresql-standalone deployment may be recorded as deleted: the controller's own
 * answer to "is the final backup there", asked before the record that starts the destroy of the
 * machine and its volume is written (see `ServiceManager.deletionHold`).
 *
 * The undeploy of the role takes that backup and fails the run when it cannot (see the role's
 * `undeploy.yml`). This does not trust the run: it asks the server whether a cluster's data is
 * there at all, and if so asks the repository for a full backup taken since the delete was
 * requested. Only the repository knows what it holds, and the volume is the last copy of the data
 * once the machine goes.
 *
 * Asked once per run of the destroy job, so nothing here is cached.
 */
@Component
class PostgresqlFinalBackupCheck(
    private val serverService: ServerService,
    private val pgbackrestInfo: PgbackrestInfo,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Whether [deployment] may be recorded as deleted.
     *
     * A deployment that never had a server wrote nothing anywhere and is not held. One with a
     * server is held while the server cannot be asked, while its instance directory holds a
     * cluster that the repository shows no full backup of since [DeploymentEntity.deletionRequested],
     * and while the repository cannot be read. An instance directory without a cluster is a deploy
     * that never got as far as `initdb`, and has nothing to back up.
     */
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
        /** A directory test, nothing that touches the repository. */
        val PROBE_TIMEOUT = 30.seconds

        /**
         * The instance's own directory on the volume: `<base data dir>/<instance id>`, the parent
         * of the cluster's `<version>` directory. Probed rather than the cluster directory, so a
         * cluster of any major version counts; see `PostgresStandaloneRole.dataDir`.
         */
        fun instanceDir(deployment: DeploymentEntity): String =
            "${ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY)}/" +
                ModelConstants.postgresInstanceResourceName(deployment)

        /**
         * Prints the first `PG_VERSION` of a cluster below [instanceDir], or nothing when the
         * directory is missing or holds none. As root, because initdb makes the cluster directory
         * 0700. Exits 0 either way, so a non-zero exit is the session, not the answer.
         */
        fun clusterPresentCommand(instanceDir: String): String {
            require('"' !in instanceDir && '\'' !in instanceDir && '\n' !in instanceDir) {
                "the instance directory must not carry a quote or a line break, got '$instanceDir'"
            }
            val find = "find \"$instanceDir\" -mindepth 2 -maxdepth 2 -name PG_VERSION -print -quit"
            return "sudo -n sh -c 'if [ -d \"$instanceDir\" ]; then $find; fi'"
        }

        /**
         * The decision, from what the server and the repository said. Here without the ssh, so
         * the cases can be read and tested as a table.
         *
         * [requestedAt] is compared against the backup's own stop time, which the server's clock
         * wrote. A server whose clock runs behind holds its delete until a backup reads as later;
         * the other direction, a backup from before the stop reading as later, would need a clock
         * ahead by the whole gap between the last scheduled backup and the delete request.
         */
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
