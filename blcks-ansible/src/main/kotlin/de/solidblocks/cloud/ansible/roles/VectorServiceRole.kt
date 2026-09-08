package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** How a line in a shipped log file is written. */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class VectorFileFormat {
    /** One line per record, shipped as it stands. */
    text,

    /** What PostgreSQL writes with `log_destination = 'jsonlog'`: one json document per record. */
    postgres_json,
}

/**
 * Ships the journal of [units] to VictoriaLogs, and the server's own cpu, memory and disk to
 * VictoriaMetrics when [victoriaMetricsUrl] is given. Everything is labelled with the ids of what
 * runs on the server, and [victoriaLogsToken] is the server's own write secret. The units are
 * passed as JSON, because a role variable can only be a string; the role reads either form.
 *
 * [logFiles] are shipped beside the journal, for a service that writes its own log - a database,
 * for example. They arrive as finished absolute patterns.
 *
 * [dataDir] is where the shipper keeps how far it got. It arrives finished, from `ModelConstants`:
 * the role must not join ids into a path of its own - see doc/architecture/STORAGE.md.
 */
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
    /** Log files shipped beside the journal, as absolute path patterns. */
    val logFiles: List<String> = emptyList(),
    /** How a line in [logFiles] is written. */
    val logFilesFormat: VectorFileFormat = VectorFileFormat.text,
    /**
     * Group that may read [logFiles]; the shipper's user joins it, because a log file belongs to
     * whoever wrote it.
     */
    val logFilesGroup: String? = null,
    /** The unit label put on records read from [logFiles]. Null takes the single shipped unit. */
    val logFilesUnit: String? = null,
    /**
     * Whether the shipped units write their log as ECS json. The shipper then reads a message as a
     * document, so level, logger and stack trace arrive as fields rather than as text.
     */
    val structuredLogging: Boolean = false,
    /**
     * Base url of the metric store the host metrics go to, or null to ship none. The secret is
     * [victoriaLogsToken]: one token per server, which vmauth routes by path for both stores.
     */
    val victoriaMetricsUrl: String? = null,
    /** How often the host is sampled, in seconds. */
    val metricsIntervalSeconds: Int = DEFAULT_METRICS_INTERVAL_SECONDS,
    /**
     * Prometheus endpoints on this server scraped beside the host's own readings, for example an
     * exporter beside a database. Absolute urls, from whoever installed what answers them.
     */
    val scrapeEndpoints: List<String> = emptyList(),
) : TypedRole {
    init {
        require(units.isNotEmpty()) { "at least one unit is required" }
        require(units.all { it.endsWith(".service") }) { "units must be full unit names ending in .service" }
        require(dataDir.startsWith("/")) { "dataDir must be an absolute path, got '$dataDir'" }
        // a relative pattern would resolve against whatever directory the shipper was started
        // in, which is not a directory anybody chose
        require(logFiles.all { it.startsWith("/") }) { "logFiles must be absolute path patterns, got $logFiles" }
        require(logFiles.isNotEmpty() || logFilesFormat == VectorFileFormat.text) {
            "logFilesFormat says how a shipped file is read, and no file is shipped"
        }
        require(metricsIntervalSeconds > 0) { "metricsIntervalSeconds must be positive, got $metricsIntervalSeconds" }
        // a scrape with nowhere to send what it reads is work for nothing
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
            // stated either way, so a machine that shipped metrics and no longer should stops
            "vector_service_metrics_url" to victoriaMetricsUrl.orEmpty(),
            "vector_service_metrics_interval_seconds" to metricsIntervalSeconds.toString(),
            "vector_service_scrape_endpoints" to Json.encodeToString(scrapeEndpoints),
        )

    /**
     * The token is minted per call and signed with a random nonce, so it differs every time this
     * role is built for one server. In the fingerprint it would apply the roles again on every
     * diff. What it carries - tenant, environment, service - is in the vars beside it.
     */
    override val volatileVars = setOf("vector_service_victorialogs_token")

    /** The same role told the shipper must be absent: it stops shipping and drops its cursor. */
    override val removalVars: Map<String, String> = vars + ("vector_service_undeploy" to "true")

    companion object {
        /** Often enough to see a machine fill up or run hot, rarely enough to stay cheap. */
        const val DEFAULT_METRICS_INTERVAL_SECONDS = 30
    }
}
