package de.solidblocks.cloud.backend.deployment

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.victorialogs.LogRecord
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.VictoriaLogsManager
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class DeploymentLogLine(
    val time: Instant,
    val message: String,
    val level: LogLevel?,
    val server: String?,
    val version: Int?,
)

data class DeploymentLogPage(
    val lines: List<DeploymentLogLine>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
    val windowStart: Instant,
    val windowEnd: Instant,
)

@Component
class DeploymentLogsService(
    private val victoriaLogsManager: VictoriaLogsManager,
    private val deploymentService: DeploymentService,
) {
    private val mapper = ObjectMapper()

    private val versions = ConcurrentHashMap<DeploymentResourceId, Int>()

    fun page(
        deployment: DeploymentEntity,
        page: Int,
        pageSize: Int,
        search: String?,
        until: Instant?,
        deploymentOnly: Boolean = true,
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(page >= 0) { "page must not be negative" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "page size must be between 1 and $MAX_PAGE_SIZE" }

        val end = until ?: now
        val start = end.minus(WINDOW)
        val filter = filter(deployment, search, deploymentOnly)
        val tenant = tenant(deployment)

        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", start, end, pageSize, page * pageSize, tenant)
                .toLines(deployment)
        val total =
            victoriaLogsManager
                .query("$filter | stats count() as $COUNT_FIELD", start, end, null, null, tenant)
                .firstOrNull()
                ?.fields
                ?.get(COUNT_FIELD)
                ?.toLongOrNull() ?: 0

        return DeploymentLogPage(lines, total, page, pageSize, start, end)
    }

    fun since(
        deployment: DeploymentEntity,
        since: Instant,
        limit: Int,
        search: String?,
        deploymentOnly: Boolean = true,
        now: Instant = Instant.now(),
    ): DeploymentLogPage {
        require(limit in 1..MAX_PAGE_SIZE) { "limit must be between 1 and $MAX_PAGE_SIZE" }

        val filter = "${filter(deployment, search, deploymentOnly)} _time:($since, $now]"
        val lines =
            victoriaLogsManager
                .query("$filter | sort by (_time) desc", since, now.plusSeconds(1), limit, null, tenant(deployment))
                .toLines(deployment)

        return DeploymentLogPage(lines, lines.size.toLong(), 0, limit, since, now)
    }

    private fun tenant(deployment: DeploymentEntity) =
        LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

    private fun filter(
        deployment: DeploymentEntity,
        search: String?,
        deploymentOnly: Boolean,
    ): String {
        val stream =
            "_stream:{tenant_resource_id=${quoted(deployment.service.resourceGroup.tenant.resourceId)}," +
                "environment_resource_id=${quoted(deployment.environment.resourceId)}," +
                "service_resource_id=${quoted(deployment.service.resourceId)}," +
                "scope=\"$SCOPE\"}"
        val own =
            if (deploymentOnly) " deployment_resource_id:${quoted(deployment.resourceId)}" else ""
        val phrase = search?.takeIf { it.isNotBlank() }?.let { " _msg:i(${phrase(it)})" }.orEmpty()

        return "$stream$own$phrase"
    }

    private fun quoted(resourceId: EntityResourceId): String {
        require(RESOURCE_ID.matches(resourceId.id)) { "unexpected resource id '$resourceId'" }
        return "\"$resourceId\""
    }

    private fun phrase(search: String) = "\"" + search.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun List<LogRecord>.toLines(deployment: DeploymentEntity): List<DeploymentLogLine> =
        map { record ->
            DeploymentLogLine(
                time = record.time,
                message = record.message,
                level = record.level(),
                server = record.fields[SERVER_FIELD],
                version = record.deploymentResourceId()?.let { version(it, deployment) },
            )
        }

    private fun LogRecord.deploymentResourceId() = fields[DEPLOYMENT_FIELD]?.takeIf { it.isNotBlank() }?.let(::DeploymentResourceId)

    private fun version(
        id: DeploymentResourceId,
        deployment: DeploymentEntity,
    ): Int? {
        versions[id]?.let { return it }
        if (id == deployment.resourceId) return deployment.version.also { versions[id] = it }

        if (versions.size >= MAX_CACHED_VERSIONS) versions.clear()

        val permissions = ResourcePermissions.tenantPermissions(deployment.service.resourceGroup.tenant.name)
        return deploymentService.get(id, permissions)?.version?.also { versions[id] = it }
    }

    private fun LogRecord.level(): LogLevel? =
        LEVEL_FIELDS.firstNotNullOfOrNull { fields[it]?.let(LogLevel::ofWord) }
            ?: message.jsonLevel()
            ?: fields[PRIORITY_FIELD]?.toIntOrNull()?.let(LogLevel::ofPriority)

    private fun String.jsonLevel(): LogLevel? {
        if (!trimStart().startsWith("{")) return null
        val root = runCatching { mapper.readTree(this) }.getOrNull()?.takeIf { it.isObject } ?: return null

        return LEVEL_FIELDS.firstNotNullOfOrNull { name ->
            val node =
                root.get(name)
                    ?: name.split(".").fold<String, JsonNode?>(root) { parent, part -> parent?.get(part) }
            node?.takeIf { it.isTextual }?.asText()?.let(LogLevel::ofWord)
        }
    }

    companion object {
        val WINDOW: Duration = Duration.ofDays(7)

        const val DEFAULT_PAGE_SIZE = 100

        const val MAX_PAGE_SIZE = 500

        private const val SCOPE = "service"

        private const val COUNT_FIELD = "n"

        private const val PRIORITY_FIELD = "priority"
        private const val SERVER_FIELD = "server_resource_id"

        private const val DEPLOYMENT_FIELD = "deployment_resource_id"

        private const val MAX_CACHED_VERSIONS = 1000

        private val LEVEL_FIELDS =
            listOf("level", "log.level", "log_level", "loglevel", "severity", "severity_text", "error_severity")

        private val RESOURCE_ID = Regex("^[a-z0-9]{1,64}$")
    }
}
