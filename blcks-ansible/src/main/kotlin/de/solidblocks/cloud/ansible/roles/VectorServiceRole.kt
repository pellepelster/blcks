package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Suppress("ktlint:standard:enum-entry-name-case")
enum class VectorFileFormat {
    text,

    postgres_json,
}

data class VectorServiceRole(
    val units: List<String>,
    val tenantResourceId: TenantResourceId,
    val environmentResourceId: EnvironmentResourceId,
    val serviceResourceId: ServiceResourceId,
    val deploymentResourceId: DeploymentResourceId,
    val serverResourceId: ServerResourceId,
    val victoriaLogsUrl: String,
    val victoriaLogsToken: String,
    val dataDir: String,
    val logFiles: List<String> = emptyList(),
    val logFilesFormat: VectorFileFormat = VectorFileFormat.text,
    val logFilesGroup: String? = null,
    val logFilesUnit: String? = null,
    val structuredLogging: Boolean = false,
    val victoriaMetricsUrl: String? = null,
    val metricsIntervalSeconds: Int = DEFAULT_METRICS_INTERVAL_SECONDS,
    val scrapeEndpoints: List<String> = emptyList(),
) : TypedRole {
    init {
        require(units.isNotEmpty()) { "at least one unit is required" }
        require(units.all { it.endsWith(".service") }) { "units must be full unit names ending in .service" }
        require(dataDir.startsWith("/")) { "dataDir must be an absolute path, got '$dataDir'" }
        require(logFiles.all { it.startsWith("/") }) { "logFiles must be absolute path patterns, got $logFiles" }
        require(logFiles.isNotEmpty() || logFilesFormat == VectorFileFormat.text) {
            "logFilesFormat says how a shipped file is read, and no file is shipped"
        }
        require(metricsIntervalSeconds > 0) { "metricsIntervalSeconds must be positive, got $metricsIntervalSeconds" }
        require(scrapeEndpoints.isEmpty() || victoriaMetricsUrl != null) {
            "scrapeEndpoints needs a metrics url to ship to"
        }
    }

    override val name = "blcks.cloud.vector_service"

    override val vars: Map<String, String> =
        mapOf(
            "vector_service_units" to Json.encodeToString(units),
            "vector_service_tenant_resource_id" to tenantResourceId.id,
            "vector_service_environment_resource_id" to environmentResourceId.id,
            "vector_service_service_resource_id" to serviceResourceId.id,
            "vector_service_deployment_resource_id" to deploymentResourceId.id,
            "vector_service_server_resource_id" to serverResourceId.id,
            "vector_service_victorialogs_url" to victoriaLogsUrl,
            "vector_service_victorialogs_token" to victoriaLogsToken,
            "vector_service_data_dir" to dataDir,
            "vector_service_log_files" to Json.encodeToString(logFiles),
            "vector_service_log_files_format" to logFilesFormat.name,
            "vector_service_log_files_group" to logFilesGroup.orEmpty(),
            "vector_service_log_files_unit" to logFilesUnit.orEmpty(),
            "vector_service_structured_logging" to structuredLogging.toString(),
            "vector_service_metrics_url" to victoriaMetricsUrl.orEmpty(),
            "vector_service_metrics_interval_seconds" to metricsIntervalSeconds.toString(),
            "vector_service_scrape_endpoints" to Json.encodeToString(scrapeEndpoints),
        )

    override val volatileVars = setOf("vector_service_victorialogs_token")

    override val removalVars: Map<String, String> = vars + ("vector_service_undeploy" to "true")

    companion object {
        const val DEFAULT_METRICS_INTERVAL_SECONDS = 30
    }
}
