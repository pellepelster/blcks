package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Ships the journal of [units] to VictoriaLogs, every record labelled with the ids of what runs
 * on the machine, with [victoriaLogsToken] as the machine's own write credential. The units are
 * passed as JSON because a role variable can only be a string; the role reads either form.
 *
 * [dataDir] is where the shipper keeps how far it got. It arrives finished, from
 * `ModelConstants`: the role holds the ids it labels records with, but it must not join them
 * into a path of its own - see ARCHITECTURE.md.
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
    /**
     * Whether the shipped units write their log as ECS json. The shipper then reads a record's
     * message as a document rather than a line, so the level, logger and stack trace the writer
     * named arrive as fields instead of as text nothing can query.
     */
    val structuredLogging: Boolean = false,
) : TypedRole {
    init {
        require(units.isNotEmpty()) { "at least one unit is required" }
        require(units.all { it.endsWith(".service") }) { "units must be full unit names ending in .service" }
        require(dataDir.startsWith("/")) { "dataDir must be an absolute path, got '$dataDir'" }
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
            "vector_service_structured_logging" to structuredLogging.toString(),
        )
}
