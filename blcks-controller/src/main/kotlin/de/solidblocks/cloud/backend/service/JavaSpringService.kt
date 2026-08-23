package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleFile
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.service.model.ArtifactConfigurationOption
import de.solidblocks.cloud.backend.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.DropdownChoice
import de.solidblocks.cloud.backend.service.model.ListConfigurationOption
import de.solidblocks.cloud.backend.service.model.NumberConfigurationOption
import de.solidblocks.cloud.backend.service.model.RangeValidator
import de.solidblocks.cloud.backend.service.model.RequiredValidator
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.valueOf
import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import org.springframework.context.annotation.Lazy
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
    private val secretService: SecretService,
    private val serverService: ServerService,
    private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    // lazy: it collects all managers, this one included
    @Lazy private val serviceService: ServiceService,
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

    /**
     * The ports the application listens on. A list rather than a single port: an application may
     * serve http and a management or metrics port beside it, and each carries its own protocol.
     */
    private val portsOption =
        ListConfigurationOption(
            attribute = PORTS,
            options =
                listOf(
                    NumberConfigurationOption(
                        "port",
                        required = true,
                        title = "Port",
                        validators = listOf(RequiredValidator(), RangeValidator(min = 1, max = MAX_PORT)),
                    ),
                    // what is spoken on the port, not just how it is carried: a spring
                    // application serves http, and knowing that is what lets anything in front
                    // of it (a proxy, a health check) treat the port as more than an open socket
                    ChoiceConfigurationOption.dropdown(
                        "protocol",
                        choices = listOf(DropdownChoice("HTTP", "http"), DropdownChoice("TCP", "tcp")),
                        required = true,
                        title = "Protocol",
                    ),
                ),
            title = "Ports",
            description = "The ports the application listens on.",
            summary = "{port}/{protocol}",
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
                    // its own container: what the application is reached on, beside what it runs
                    ConfigurationOptionContainer(
                        id = "network",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Ports",
                        options = listOf(portsOption),
                    ),
                ),
            ),
        )

    /**
     * The machine the application runs on, with the common role applied to it.
     *
     * The server entity the deployment targets is what everything here is named and keyed by, and
     * its provider decides what the machine actually is - a hetzner server, a libvirt domain. This
     * asks that provider's factory for one and applies the roles to whatever comes back, so
     * nothing here is specific to where the deployment lands.
     *
     * The key pair was minted when the server was created: the public half goes to the provider so
     * the machine comes up with it installed, the private half stays a lookup that ansible
     * resolves when it connects.
     *
     * A deployment without a server provisions nothing - there is nowhere to put it yet.
     */
    override fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val groupName = ModelConstants.resourceGroupName(deployment)

        val server = deployment.server ?: return ResourceGroup(groupName)
        val serverName = serverName(deployment.environment.tenant.name, deployment.environment.name, deployment.service.name)

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("deployment ${deployment.id.uuid} references unknown server ${server.id.uuid}")

        val publicKey =
            secretService.get(SecretType.ServerSshPublicKey, server.id)
                ?: throw IllegalStateException("server '${server.name.name}' has no ssh public key")

        val privateKey = SecretLookup(SecretType.ServerSshPrivateKey, server.id)

        val machine =
            serverResourcesFactoryRegistry
                .forProvider(view.serverType.provider)
                .create(
                    ServerRequest(
                        serverName,
                        server.id,
                        view.serverType,
                        sshPublicKey = publicKey,
                        sshPublicKeyLookup = SecretLookup(SecretType.ServerSshPublicKey, server.id),
                        sshPrivateKey = privateKey,
                    ),
                )

        val roles =
            AnsibleRoles(
                machine.server,
                privateKey,
                listOfNotNull(CommonRole(), javaServiceRole(deployment)),
                dependsOn = machine.resources.toSet(),
            )

        return ResourceGroup(groupName, machine.resources + roles)
    }

    /**
     * The role that runs the application, or null while the deployment has none to run - a service
     * whose artifact was never selected deploys the bare machine rather than failing.
     *
     * The artifact comes from the configuration version the deployment pinned, so a deployment
     * keeps rolling out what it was created with even after a newer generation was selected. Its
     * bytes stay in the blob store: [RoleFile] hands the role a reader, and the provisioner stages
     * them beside the playbook for the run that needs them.
     */
    private fun javaServiceRole(deployment: DeploymentEntity): JavaServiceRole? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)

        val configuration = serviceService.getConfiguration(service.id, permissions, deployment.version) ?: return null
        val selected =
            frontendConfiguration.editor
                .valueOf(configuration, artifactOption)
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?: return null

        val artifact = artifactService.get(ArtifactId(selected), permissions) ?: return null

        // read once to decide how it is started; the role reads it again to upload it
        val fileType =
            artifactService.open(artifact)?.use { detectFileType(it) }
                ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")

        val file =
            RoleFile(artifact.filename) {
                artifactService.open(artifact)
                    ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")
            }

        return when (fileType) {
            is JavaSpringFileType.Jar -> JavaServiceRole(service.resourceId.id, jar = file)
            is JavaSpringFileType.Dist -> JavaServiceRole(service.resourceId.id, zip = file, zipBin = fileType.bin)
            // selecting it checked this, so bytes that cannot be started here are a changed
            // artifact or a storage fault - either way the deployment must not silently skip it
            is JavaSpringFileType.Error ->
                throw IllegalStateException("'${artifact.filename}' of service '${service.name.name}' ${fileType.message}")
        }
    }

    /**
     * A new service listens where a spring boot application listens unless it is told otherwise,
     * so the common case needs no trip through the editor. Only an untouched attribute is seeded:
     * a create that named its own ports - an empty list included - keeps them.
     */
    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> =
        if (configuration.containsKey(PORTS)) {
            configuration
        } else {
            configuration + (PORTS to listOf(mapOf("port" to "$DEFAULT_PORT", "protocol" to DEFAULT_PROTOCOL)))
        }

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = duplicatePorts(configuration) + validateSelectedArtifact(existing, configuration)

    /**
     * There is nothing to run without an application. Selecting one already checked that it is
     * this service's own and that it can be started, so a deployable version is one that names an
     * artifact which still passes that check - a generation whose bytes went missing does not.
     */
    override fun validateOnDeploy(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val selected = frontendConfiguration.editor.valueOf(configuration, artifactOption)
        if (selected.isNullOrBlank()) {
            return listOf(
                ErrorMessage(
                    ErrorCodes.REQUIRED,
                    artifactOption.attribute,
                    "service '${service.name.name}' has no application selected to deploy",
                ),
            )
        }
        return validateSelectedArtifact(service, configuration)
    }

    /**
     * Each port on its own is checked by the option; that two entries name the same one is a rule
     * only this service can state - the machine cannot listen twice on one port and protocol.
     */
    private fun duplicatePorts(configuration: Map<String, Any>): List<ErrorMessage> =
        frontendConfiguration.editor
            .valueOf(configuration, portsOption)
            .orEmpty()
            .map { "${it["port"]}/${it["protocol"]}" }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .map { ErrorMessage(ErrorCodes.DUPLICATE_VALUE, portsOption.attribute, "port '$it' is listed more than once") }

    /**
     * The selected generation has to be one of this service's own uploads - the id arrives from the
     * client, and one naming another service's artifact would otherwise run that service's code
     * here - and its bytes have to be something that can actually be started. Selecting is the act
     * that decides what runs, so it is where the content is checked; an upload on its own only
     * parks a generation beside the others.
     */
    private fun validateSelectedArtifact(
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
            return listOf(ErrorMessage(ErrorCodes.UNKNOWN_ARTIFACT, artifactOption.attribute, "'$selected' is not a jar of this service"))
        }

        // a row that outlived its bytes is a storage fault, not a bad selection; the download
        // endpoint is where that surfaces
        val fileType = artifactService.open(artifact)?.use { detectFileType(it) } ?: return emptyList()

        return when (fileType) {
            is JavaSpringFileType.Jar, is JavaSpringFileType.Dist -> emptyList()
            is JavaSpringFileType.Error ->
                listOf(ErrorMessage(fileType.code, artifactOption.attribute, "'${artifact.filename}' ${fileType.message}"))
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
        const val TYPE = "java-spring"

        /** Configuration attribute the selected artifact's id is stored under. */
        const val ARTIFACT = "artifact"

        /** Configuration attribute the listen ports are stored under. */
        const val PORTS = "ports"

        /** Highest port a machine can listen on. */
        const val MAX_PORT = 65535

        /** Where a spring boot application listens unless it was configured otherwise. */
        const val DEFAULT_PORT = 8080

        const val DEFAULT_PROTOCOL = "http"

        /** 512 MiB; a fat jar is large, but an upload past this is a mistake. */
        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024
    }
}
