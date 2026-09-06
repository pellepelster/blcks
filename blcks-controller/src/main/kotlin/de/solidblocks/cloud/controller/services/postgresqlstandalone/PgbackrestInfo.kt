package de.solidblocks.cloud.controller.services.postgresqlstandalone

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestBackup
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStanza
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestStatus
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

/**
 * Asks a postgresql-standalone deployment what its pgBackRest repository holds.
 *
 * The repository is the only thing that knows this. blcks keeps no record of the backups: a timer
 * on the server makes them, the retention pgBackRest applies removes them, and a server that
 * replaces another one reads the backups of the server before it. So the answer is read on the
 * server every time it is asked for.
 *
 * `pgbackrest info` runs as the `postgres` user, which is the user that may read the stanza
 * configuration and the repository secret. It is asked for its JSON output and not for its text
 * output because the answer is data - labels, times and sizes that the console shows in a list.
 */
@Component
class PgbackrestInfo(
    private val serverService: ServerService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * The stanza of [deployment], read on its server. Null while the machine cannot be asked yet:
     * the deployment has no machine, or the machine has not reported the ssh access to reach it
     * with. That is a rollout that has not finished, not a fault, and a reader of the backups is
     * told what an empty repository is told - there is nothing there yet.
     *
     * Throws when the machine is there and does not answer, or when pgBackRest does not. A
     * repository that cannot be read is not a failure of that kind: pgBackRest reports it as a
     * status code, and the caller gets a stanza whose [PgbackrestStatus.code] says so.
     *
     * Answered from the cache for a minute, keyed by the deployment - the repository belongs to
     * one instance in one environment, and two deployments of a service are two servers with two
     * repositories. A reader opening the tab of a service that runs in several environments would
     * otherwise cost one ssh session per environment per render; see
     * [CacheConfiguration.POSTGRESQL_BACKUPS] for why a minute is the window.
     */
    @Cacheable(CacheConfiguration.POSTGRESQL_BACKUPS, key = "#deployment.id.uuid")
    fun read(deployment: DeploymentEntity): PgbackrestStanza? {
        val stanza = stanza(deployment)

        val server = deployment.server

        if (server == null) {
            logger.debug { "${deployment.logText()} has no server yet, so it has no repository to read" }
            return null
        }

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("${deployment.logText()} references unknown ${server.logText()}")

        val access = serverService.sshAccess(view.server)

        if (access == null) {
            logger.debug { "${server.logText()} cannot be reached over ssh yet, so its repository cannot be read" }
            return null
        }

        val output =
            SSHClient(
                access.host,
                SSHKeyUtils.loadKey(access.privateKey),
                HostVerification.Pinned(access.hostPublicKey),
                username = access.user,
            ).use { ssh ->
                val command = infoCommand(stanza)
                val result = ssh.command(command, INFO_TIMEOUT)

                if (result.exitCode != 0) {
                    throw IllegalStateException("'$command' exited with ${result.exitCode}: ${result.stdErr.trim()}")
                }

                result.stdOut
            }

        val info = parse(output, stanza)

        // pgBackRest's own words about a repository it cannot read go here and nowhere else: the
        // reader of the console gets a message of its own, so nothing of the server's leaks into
        // the api (see `PostgresqlBackupsResponse.error`).
        if (info.status.code !in READABLE_CODES) {
            logger.warn {
                "${deployment.logText()} reports stanza '$stanza' as unreadable " +
                    "(code ${info.status.code}: ${info.status.message})"
            }
        } else {
            logger.debug { "${deployment.logText()} read the pgbackrest info of stanza '$stanza'" }
        }

        return info
    }

    companion object {
        private val mapper = ObjectMapper()

        /** The stanza of a deployment is the id its instance runs under on the server. */
        fun stanza(deployment: DeploymentEntity) = ModelConstants.postgresInstanceResourceName(deployment)

        /**
         * Reading the repository goes over the network to the blob store, so this is longer than
         * what a command that only touches the server gets.
         */
        val INFO_TIMEOUT = 2.minutes

        /**
         * `sudo -n` never asks for a password: a prompt that nothing answers would hold the session
         * until the timeout instead of failing.
         */
        fun infoCommand(stanza: String) = "sudo -n -u postgres pgbackrest --stanza=$stanza --output=json info"

        /**
         * What `pgbackrest --output=json info` says about [stanza].
         *
         * pgBackRest answers with an array that holds one entry for each stanza, and with an empty
         * array for a repository it found nothing in. An empty answer becomes code 99, the code
         * pgBackRest itself gives a repository it cannot read, so a caller has one place to look
         * for what is wrong.
         *
         * Unknown fields are ignored and absent fields read as null: the output of pgBackRest grows
         * between its versions, and a field this reader does not know must not fail the read.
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

        /**
         * The codes of a repository this service can reason about: 0 is ok, 1 is a stanza that
         * was not created yet and 2 is one that holds no backup. Anything else describes a
         * repository that cannot be read.
         */
        val READABLE_CODES = setOf(0, 1, 2)

        /** The code pgBackRest gives a repository it cannot read. */
        const val MISSING_CODE = 99

        const val MISSING_MESSAGE = "pgbackrest info returned no data for the stanza"
    }
}
