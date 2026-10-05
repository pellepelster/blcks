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

@Component
class PgbackrestInfo(
    private val serverService: ServerService,
) {
    private val logger = KotlinLogging.logger {}

    @Cacheable(CacheConfiguration.POSTGRESQL_BACKUPS, key = "#deployment.id.uuid")
    fun read(deployment: DeploymentEntity): PgbackrestReadResult = readNow(deployment)

    @CacheEvict(CacheConfiguration.POSTGRESQL_BACKUPS, key = "#deployment.id.uuid")
    fun forget(deployment: DeploymentEntity) {
    }

    fun readNow(deployment: DeploymentEntity): PgbackrestReadResult {
        val stanza = stanza(deployment)

        val server = deployment.server

        if (server == null) {
            logger.debug { "${deployment.logText()} has no server yet, so it has no repository to read" }
            return PgbackrestReadResult.NoMachine
        }

        val view = serverService.get(server.id, adminPermissions())

        if (view == null) {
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

        fun stanza(deployment: DeploymentEntity) = ModelConstants.postgresInstanceResourceName(deployment)

        val INFO_TIMEOUT = 2.minutes

        fun infoCommand(stanza: String) = "sudo -n -u postgres pgbackrest --stanza=$stanza --output=json info"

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

        private fun JsonNode.number() = takeIf { it.isNumber }?.asLong()

        private fun JsonNode.text() = takeIf { it.isTextual }?.asText()

        const val MISSING_CODE = 99

        const val MISSING_MESSAGE = "pgbackrest info returned no data for the stanza"
    }
}
