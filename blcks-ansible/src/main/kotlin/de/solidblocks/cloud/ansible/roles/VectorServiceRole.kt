package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Ships the journal of [units] to VictoriaLogs, every record labelled with the ids of what runs
 * on the machine. The units are passed as JSON because a role variable can only be a string;
 * the role reads either form.
 */
data class VectorServiceRole(
    val units: List<String>,
    val tenantResourceId: String,
    val environmentResourceId: String,
    val serviceResourceId: String,
    val deploymentResourceId: String,
    val serverResourceId: String,
    val victoriaLogsUrl: String,
    val victoriaLogsUser: String,
    val victoriaLogsPassword: String,
) : TypedRole {
    init {
        require(units.isNotEmpty()) { "at least one unit is required" }
        require(units.all { it.endsWith(".service") }) { "units must be full unit names ending in .service" }
    }

    override val name = "blcks.cloud.vector_service"

    override val vars: Map<String, String> =
        mapOf(
            "vector_service_units" to Json.encodeToString(units),
            "vector_service_tenant_resource_id" to tenantResourceId,
            "vector_service_environment_resource_id" to environmentResourceId,
            "vector_service_service_resource_id" to serviceResourceId,
            "vector_service_deployment_resource_id" to deploymentResourceId,
            "vector_service_server_resource_id" to serverResourceId,
            "vector_service_victorialogs_url" to victoriaLogsUrl,
            "vector_service_victorialogs_user" to victoriaLogsUser,
            "vector_service_victorialogs_password" to victoriaLogsPassword,
        )
}
