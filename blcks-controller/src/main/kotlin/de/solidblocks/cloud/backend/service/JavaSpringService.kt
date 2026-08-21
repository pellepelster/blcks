package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.service.model.ArtifactConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.valueOf
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Java Spring services: a name and the application to run - an executable jar or a Gradle
 * distribution archive. The create wizard is the registry's standard "General" step - the
 * application can only be uploaded once the service exists, so it belongs to the editor - and the
 * editor shows that (immutable) name back beside the file picker. Unlike [PagesService], a new one
 * gets no deployment until one is created for it explicitly.
 *
 * Uploading stores a new generation right away; this option's value is the generation the service
 * is set to run, so saving the editor is what selects one, and an earlier generation can be
 * selected again. A deployment pins whatever was selected when it was created.
 */
@Component
class JavaSpringService(
    private val artifactService: ArtifactService,
) : ServiceManager {
    override val type = TYPE

    private val artifactOption =
        ArtifactConfigurationOption(
            attribute = ARTIFACT,
            artifactType = ArtifactType.JavaSpringJar.artifactName,
            title = "Application archive",
            description = "The jar or distribution this service runs. Uploading keeps the previous one, so a deployment can stay on it.",
            accept = ".jar,.zip",
            maxSizeBytes = MAX_JAR_SIZE_BYTES,
        )

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            // no extra steps: the registry's standard "General" step (required name)
            // is the whole create dialog
            ServiceFrontendConfigurationCreateWizard(
                "Java Spring",
                emptyList(),
                description = "Spring Boot applications, deployed and run",
            ),
            ServiceFrontendConfigurationEditor(
                "Java Spring",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options =
                            listOf(
                                TextConfigurationOption("name", title = "Name", readonly = true),
                                artifactOption,
                            ),
                    ),
                ),
            ),
        )

    /**
     * A single server to run the application on. Its name is the service's resource id, so the
     * server a deployment reconciles is identifiable as this service's without consulting the
     * database, and re-running the diff finds the same one rather than creating another.
     *
     * Size and location are fixed for now: nothing in the editor asks for them yet, so a value
     * here is the only value there is.
     */
    override fun createResourceGroup(service: ServiceEntity): ResourceGroup =
        ResourceGroup(
            service.resourceId.id,
            listOf(
                HetznerServer(
                    service.resourceId.id,
                    DEFAULT_LOCATION,
                    DEFAULT_SERVER_TYPE,
                    userData = "",
                ),
            ),
        )

    /**
     * The selected generation has to be one of this service's own uploads - the id arrives from the
     * client, and one naming another service's artifact would otherwise run that service's code
     * here - and its bytes have to be something that can actually be started. Selecting is the act
     * that decides what runs, so it is where the content is checked; an upload on its own only
     * parks a generation beside the others.
     */
    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val selected = frontendConfiguration.editor.valueOf(configuration, artifactOption) ?: return emptyList()
        if (selected.isBlank()) return emptyList()

        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val artifact =
            runCatching { UUID.fromString(selected) }
                .getOrNull()
                ?.let { artifactService.get(ArtifactId(it), permissions) }

        if (artifact == null || artifact.scope != existing.id || artifact.type != ArtifactType.JavaSpringJar) {
            return listOf(ErrorMessage("UNKNOWN_ARTIFACT", artifactOption.attribute, "'$selected' is not a jar of this service"))
        }

        // a row that outlived its bytes is a storage fault, not a bad selection; the download
        // endpoint is where that surfaces
        val layout = artifactService.open(artifact)?.use { javaSpringArtifactLayout(it) } ?: return emptyList()

        return when (layout) {
            JavaSpringArtifactLayout.ExecutableJar, JavaSpringArtifactLayout.Distribution -> emptyList()
            JavaSpringArtifactLayout.NotAnArchive ->
                listOf(
                    ErrorMessage(
                        "INVALID_ARTIFACT",
                        artifactOption.attribute,
                        "'${artifact.filename}' is not a jar or zip archive",
                    ),
                )
            JavaSpringArtifactLayout.NoEntryPoint ->
                listOf(
                    ErrorMessage(
                        "UNRUNNABLE_ARTIFACT",
                        artifactOption.attribute,
                        "'${artifact.filename}' names no Main-Class in its manifest and is not a distribution archive",
                    ),
                )
        }
    }

    override fun referencedArtifacts(configuration: Map<String, Any>): List<ArtifactId> =
        listOfNotNull(
            frontendConfiguration.editor
                .valueOf(configuration, artifactOption)
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?.let { ArtifactId(it) },
        )

    companion object {
        /** Nothing selects these yet; they are the one size and place a service can run. */
        private val DEFAULT_LOCATION = HetznerLocation.nbg1

        private val DEFAULT_SERVER_TYPE = HetznerServerType.cx23

        const val TYPE = "java-spring"

        /** Configuration attribute the selected artifact's id is stored under. */
        const val ARTIFACT = "artifact"

        /** 512 MiB; a fat jar is large, but an upload past this is a mistake. */
        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024
    }
}
