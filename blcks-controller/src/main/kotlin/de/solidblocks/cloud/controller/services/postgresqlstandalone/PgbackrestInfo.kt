package de.solidblocks.cloud.controller.services.postgresqlstandalone

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestBackup
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestReadResult
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStanza
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStatus
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

/**
 * Asks a postgresql-standalone deployment what its pgBackRest repository holds.
 *
 * Only the repository knows. blcks keeps no record: a timer makes the backups, pgBackRest's
 * retention removes them, and a replacement server reads the backups of the one before it. So the
 * answer is read on the server every time.
 *
 * `pgbackrest info` runs as the `postgres` user, the one that may read the stanza configuration
 * and the repository secret. Its JSON output is asked for, because the answer is data.
 */
@Component
class PgbackrestInfo(
    private val serverService: ServerService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * The stanza of [deployment], read on its server.
     *
     * [PgbackrestReadResult.NoMachine] while there is no server to ask, or no ssh access reported
     * for it. [PgbackrestReadResult.NotAnswered] when the server or pgBackRest is there and does
     * not answer. A repository that cannot be read is neither: it comes back as a
     * [PgbackrestStatus.code].
     *
     * Nothing is thrown, so a failed read is cached like a successful one. Which of the three the
     * console reports as a fault is the caller's decision, because only it knows whether the first
     * rollout of the deployment is complete; see `PgbackrestReadResult.toBackupsResponse`.
     *
     * Cached per deployment, because the repository belongs to one instance in one environment.
     * Otherwise a service running in several environments would cost one ssh session per
     * environment per render, and every page of the list one more; see
     * [CacheConfiguration.POSTGRESQL_BACKUPS].
     */
    @Cacheable(CacheConfiguration.POSTGRESQL_BACKUPS, key = "#deployment.id.uuid")
    fun read(deployment: DeploymentEntity): PgbackrestReadResult = readNow(deployment)

    /**
     * Drops what was kept for [deployment], so the next [read] asks the server again.
     *
     * What the refresh of the console's backups tab calls. The entry outlives a backup by up to
     * its lifetime, and a reader who just took one has no other way to hurry it.
     */
    @CacheEvict(CacheConfiguration.POSTGRESQL_BACKUPS, key = "#deployment.id.uuid")
    fun forget(deployment: DeploymentEntity) {
        // the annotation does the work
    }

    /**
     * [read] without the cache: the answer as the server gives it now. For a decision that must
     * not be taken on a minute-old answer, such as whether the final backup of a delete is there;
     * a console render takes [read].
     */
    fun readNow(deployment: DeploymentEntity): PgbackrestReadResult {
        val stanza = stanza(deployment)

        val server = deployment.server

        if (server == null) {
            logger.debug { "${deployment.logText()} has no server yet, so it has no repository to read" }
            return PgbackrestReadResult.NoMachine
        }

        val view = serverService.get(server.id, adminPermissions())

        if (view == null) {
            // A deployment pointing at a server that is not there is a fault of the model, not of
            // the rollout, so it is reported rather than read as a machine that is on its way.
            logger.error { "${deployment.logText()} references unknown ${server.logText()}" }
            return PgbackrestReadResult.NotAnswered("the deployment references a server that is not there")
        }

        val access = serverService.sshAccess(view.server)

        if (access == null) {
            logger.debug { "${server.logText()} cannot be reached over ssh yet, so its repository cannot be read" }
            return PgbackrestReadResult.NoMachine
        }

        val command = infoCommand(stanza)

        val output =
            try {
                SSHClient(
                    access.host,
                    SSHKeyUtils.loadKey(access.privateKey),
                    HostVerification.Pinned(access.hostPublicKey),
                    username = access.user,
                ).use { ssh ->
                    val result = ssh.command(command, INFO_TIMEOUT)

                    if (result.exitCode != 0) {
                        error("'$command' exited with ${result.exitCode}: ${result.stdErr.trim()}")
                    }

                    result.stdOut
                }
            } catch (e: Exception) {
                // A machine that is down, an ssh session that failed, an apply that has not
                // installed pgbackrest yet. The reason is logged here and never answered to the
                // caller of the api: a tenant cannot act on it.
                logger.warn(e) { "${deployment.logText()} could not be asked for its backups" }
                return PgbackrestReadResult.NotAnswered(e.message ?: e.toString())
            }

        val info =
            try {
                parse(output, stanza)
            } catch (e: Exception) {
                logger.warn(e) { "${deployment.logText()} answered '$command' with output that could not be read" }
                return PgbackrestReadResult.NotAnswered(e.message ?: e.toString())
            }

        // pgBackRest's own words about a repository it cannot read go here and nowhere else: the
        // reader of the console gets a message of its own, so nothing of the server's leaks into
        // the api (see `PostgresqlBackupsResponse.error`).
        if (!info.status.readable) {
            logger.warn {
                "${deployment.logText()} reports stanza '$stanza' as unreadable " +
                    "(code ${info.status.code}: ${info.status.message})"
            }
        } else {
            logger.debug { "${deployment.logText()} read the pgbackrest info of stanza '$stanza'" }
        }

        return PgbackrestReadResult.Repository(info)
    }

    companion object {
        private val mapper = ObjectMapper()

        /** The stanza of a deployment is the id its instance runs under on the server. */
        fun stanza(deployment: DeploymentEntity) = ModelConstants.postgresInstanceResourceName(deployment)

        /** Longer than a command that only touches the server: this reads the blob store. */
        val INFO_TIMEOUT = 2.minutes

        /** `sudo -n` never prompts: a prompt nothing answers would hold the session until timeout. */
        fun infoCommand(stanza: String) = "sudo -n -u postgres pgbackrest --stanza=$stanza --output=json info"

        /**
         * What `pgbackrest --output=json info` says about [stanza].
         *
         * pgBackRest answers with one entry per stanza, and with an empty array for a repository it
         * found nothing in. An empty answer becomes code 99, the code pgBackRest gives a repository
         * it cannot read, so a caller has one place to look.
         *
         * Unknown fields are ignored and absent fields read as null, because the output grows
         * between pgBackRest versions.
         */
        fun parse(
            json: String,
            stanza: String,
        ): PgbackrestStanza {
            val entry =
                mapper
                    .readTree(json.ifBlank { "[]" })
                    .firstOrNull { it.path("name").asText() == stanza }
                    ?: return PgbackrestStanza(stanza, PgbackrestStatus(MISSING_CODE, MISSING_MESSAGE, false), emptyList())

            val status = entry.path("status")

            return PgbackrestStanza(
                name = stanza,
                status =
                    PgbackrestStatus(
                        code = status.path("code").asInt(MISSING_CODE),
                        message = status.path("message").asText(MISSING_MESSAGE),
                        backupRunning =
                            status
                                .path("lock")
                                .path("backup")
                                .path("held")
                                .asBoolean(false),
                    ),
                backups = entry.path("backup").map { backup(it) },
            )
        }

        private fun backup(node: JsonNode): PgbackrestBackup {
            val info = node.path("info")
            val repository = info.path("repository")
            val archive = node.path("archive")

            return PgbackrestBackup(
                label = node.path("label").asText(),
                type = node.path("type").asText(),
                prior = node.path("prior").text(),
                started = Instant.ofEpochSecond(node.path("timestamp").path("start").asLong()),
                stopped = Instant.ofEpochSecond(node.path("timestamp").path("stop").asLong()),
                error = node.path("error").asBoolean(false),
                databaseSizeBytes = info.path("size").asLong(),
                databaseDeltaBytes = info.path("delta").asLong(),
                repositorySizeBytes = repository.path("size").number(),
                repositoryDeltaBytes = repository.path("delta").number(),
                walStart = archive.path("start").text(),
                walStop = archive.path("stop").text(),
            )
        }

        /** A field that is absent, null or not a number reads as null and not as zero. */
        private fun JsonNode.number() = takeIf { it.isNumber }?.asLong()

        private fun JsonNode.text() = takeIf { it.isTextual }?.asText()

        /** The code pgBackRest gives a repository it cannot read. */
        const val MISSING_CODE = 99

        const val MISSING_MESSAGE = "pgbackrest info returned no data for the stanza"
    }
}
