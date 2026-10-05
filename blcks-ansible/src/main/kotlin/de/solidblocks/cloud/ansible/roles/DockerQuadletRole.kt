package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.SerialName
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
    val user: String? = null,
    val capabilities: List<String> = emptyList(),
    @SerialName("read_only")
    val readOnly: Boolean = false,
    val tmpfs: List<String> = emptyList(),
)

data class DockerQuadletRole(
    val containers: List<DockerQuadletContainer>,
) : TypedRole {
    override val name = "blcks.cloud.docker_quadlet"

    override val vars: Map<String, String> =
        mapOf("docker_quadlet_containers" to json.encodeToString(ListSerializer(DockerQuadletContainer.serializer()), containers))

    private companion object {
        val json = Json { explicitNulls = false }
    }
}
