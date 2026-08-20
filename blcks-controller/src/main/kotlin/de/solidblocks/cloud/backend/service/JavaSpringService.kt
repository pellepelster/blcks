package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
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
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Java Spring services: a name and the jar to run. The create wizard is the registry's standard
 * "General" step - the jar can only be uploaded once the service exists, so it belongs to the
 * editor - and the editor shows that (immutable) name back beside the jar picker. Unlike
 * [PagesService], a new one gets no deployment until one is created for it explicitly.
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
            title = "Application JAR",
            description = "The jar this service runs. Uploading keeps the previous one, so a deployment can stay on it.",
            accept = ".jar",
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
     * The selected generation has to be one of this service's own jars: the id arrives from the
     * client, and one naming another service's artifact would otherwise run that service's code
     * here.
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

        return if (artifact == null || artifact.scope != existing.id || artifact.type != ArtifactType.JavaSpringJar) {
            listOf(ErrorMessage("UNKNOWN_ARTIFACT", artifactOption.attribute, "'$selected' is not a jar of this service"))
        } else {
            emptyList()
        }
    }

    override fun deploymentArtifact(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ArtifactId? =
        frontendConfiguration.editor
            .valueOf(configuration, artifactOption)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?.let { ArtifactId(it) }

    companion object {
        const val TYPE = "java-spring"

        /** Configuration attribute the selected jar's artifact id is stored under. */
        const val ARTIFACT = "artifact"

        /** 512 MiB; a fat jar is large, but an upload past this is a mistake. */
        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024
    }
}
