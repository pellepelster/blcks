package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class DockerQuadletContainer(
    val name: String,
    val image: String,
    val ports: List<String> = emptyList(),
    val environment: Map<String, String> = emptyMap(),
    val volumes: List<String> = emptyList(),
    val command: String? = null,
)

data class DockerQuadletRole(
    val containers: List<DockerQuadletContainer>,
) : TypedRole {
    override val name = "blcks.cloud.docker_quadlet"

    // Role variables are strings, so the container list crosses over as JSON and
    // the role decodes it; a plain playbook passes the same structure as a list.
    override val vars: Map<String, String> =
        mapOf("docker_quadlet_containers" to json.encodeToString(ListSerializer(DockerQuadletContainer.serializer()), containers))

    private companion object {
        // Omit nulls and empty collections so an unset option never reaches the
        // unit template as a literal "None".
        val json = Json { explicitNulls = false }
    }
}
