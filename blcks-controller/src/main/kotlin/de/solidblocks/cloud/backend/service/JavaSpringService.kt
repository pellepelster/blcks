package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleFile
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.service.model.ArtifactConfigurationOption
import de.solidblocks.cloud.backend.service.model.BooleanConfigurationOption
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
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.validate
import de.solidblocks.cloud.backend.service.model.valueOf
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsProperties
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
    private val serverService: ServerService,
    private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    private val victoriaLogsProperties: VictoriaLogsProperties,
    private val logsTokenMinter: LogsTokenMinter,
    // lazy: it collects all managers, this one included
    @Lazy private val serviceService: ServiceService,
    // lazy for the same reason: it dispatches to the manager of whatever service is linked
    @Lazy private val serviceLinkService: ServiceLinkService,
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

    /**
     * Spring boot can write its console log as ECS json instead of plain text, which is what
     * lets the log store keep a record's level, logger and stack trace as fields rather than as
     * one line of text. Off by default: an application's log is what its author made it, and a
     * service is not switched to a different format behind their back.
     */
    private val structuredLoggingOption =
        BooleanConfigurationOption(
            attribute = STRUCTURED_LOGGING,
            title = "Enable structured logging",
            description =
                "Write the application log as ECS json instead of plain text, so the log store keeps " +
                    "the level, logger and stack trace as fields of their own.",
        )

    /**
     * The services this one is handed connection details of, as environment variables named
     * after each target. Only what can answer with variables is offered; the mechanism is the
     * same for any type that declares groups.
     */
    private val linksOption =
        ServiceLinkConfigurationOption(
            attribute = LINKS,
            targetTypes = listOf(PostgresqlStandaloneService.TYPE),
            title = "Links",
            description = "Services this application is handed connection details of, as environment variables.",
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
                    // how the application writes what it runs, beside what it runs and where
                    ConfigurationOptionContainer(
                        id = "logging",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Logging",
                        options = listOf(structuredLoggingOption),
                    ),
                    // what the application is told about the services beside it
                    ConfigurationOptionContainer(
                        id = "links",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Links",
                        options = listOf(linksOption),
                    ),
                ),
            ),
        )

    /**
     * The roles applied to the machine the application runs on. The machine itself is the server
     * entity's own resource group; here it is only referenced, through the lookup its provider's
     * factory hands out, and resolved when ansible connects. The deployment jobs are gated on the
     * server being ok, so the machine exists by the time this group is applied.
     *
     * A deployment without a server provisions nothing - there is nowhere to put it yet.
     */
    override fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val groupName = ModelConstants.resourceGroupName(deployment)

        val server = deployment.server ?: return ResourceGroup(groupName)

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("deployment ${deployment.id.uuid} references unknown server ${server.id.uuid}")

        val machine =
            serverResourcesFactoryRegistry
                .forProvider(view.serverType.provider)
                .lookup(server.name.name)

        val roles =
            AnsibleRoles(
                machine,
                SecretLookup(SecretType.ServerSshPrivateKey, server.id),
            ) {
                // read once and handed to both roles: the application is told to write ECS json
                // and the shipper to read it back, and a machine where only one of them was told
                // ships either json as a line of text or text parsed as nothing
                val structuredLogging = structuredLogging(deployment)

                listOfNotNull(
                    CommonRole(),
                    // the storage roots have to exist before anything writes below them, and the
                    // device the volume root is mounted from is assigned when the machine's volume
                    // is created - so it is only knowable once the machine has been resolved
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    javaServiceRole(deployment, structuredLogging),
                    vectorServiceRole(deployment, server.resourceId, structuredLogging),
                )
            }

        return ResourceGroup(groupName, listOf(roles))
    }

    /**
     * Ships the application's journal to the environment's log store, labelled with what runs on
     * the machine. The unit is the one [JavaServiceRole] installs, named after the service's
     * resource id - shipped whether or not the application is there yet, so the shipper is in
     * place when it arrives.
     *
     * The machine writes with a token minted for it alone, which the log store's proxy files
     * under the tenant and environment the token names - a machine cannot write anywhere else,
     * whatever it labels its records with.
     *
     * It is told where the store is from where *it* runs, which is not always where this
     * controller reads - see `VictoriaLogsProperties.effectiveIngestUrl`.
     */
    private fun vectorServiceRole(
        deployment: DeploymentEntity,
        serverResourceId: ServerResourceId,
        structuredLogging: Boolean,
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
            units = listOf("${service.resourceId.id}.service"),
            tenantResourceId = service.resourceGroup.tenant.resourceId,
            environmentResourceId = deployment.environment.resourceId,
            serviceResourceId = service.resourceId,
            deploymentResourceId = deployment.resourceId,
            serverResourceId = serverResourceId,
            victoriaLogsUrl = victoriaLogsProperties.effectiveIngestUrl,
            victoriaLogsToken = logsTokenMinter.mint(serverResourceId, tenant),
            // local storage: a checkpoint says how far this machine's journal has been shipped,
            // so it is worth nothing to a replacement and need not outlive the machine
            dataDir = ModelConstants.deploymentDataDir(StorageType.LOCAL, deployment, StorageConstants.VECTOR_DIRECTORY),
            // what the application writes decides what the shipper has to read: a json document
            // shipped as an opaque line reads worse in the log view than the plain text it replaced
            structuredLogging = structuredLogging,
        )
    }

    /**
     * Whether the deployment's configuration version asks for ECS json. Read on its own rather
     * than alongside the artifact: the shipper is applied whether or not an application was ever
     * selected, so [javaServiceRole]'s early returns must not decide what the shipper is told.
     */
    private fun structuredLogging(deployment: DeploymentEntity): Boolean {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)

        val configuration = serviceService.getConfiguration(service.id, permissions, deployment.version) ?: return false

        return frontendConfiguration.editor.valueOf(configuration, structuredLoggingOption) ?: false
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
    private fun javaServiceRole(
        deployment: DeploymentEntity,
        structuredLogging: Boolean,
    ): JavaServiceRole? {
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

        // resolved here, at apply time, from the pinned version: a target's address is only
        // knowable once its machine exists, and a link the version holds that cannot be resolved
        // fails the apply rather than starting the application without it
        val environment = serviceLinkService.variables(deployment, configuration, LINKS, permissions)

        return when (fileType) {
            is JavaSpringFileType.Jar ->
                JavaServiceRole(service.resourceId.id, jar = file, structuredLogging = structuredLogging, environment = environment)
            is JavaSpringFileType.Dist ->
                JavaServiceRole(
                    service.resourceId.id,
                    zip = file,
                    zipBin = fileType.bin,
                    structuredLogging = structuredLogging,
                    environment = environment,
                )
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
     *
     * The logging switch is seeded off rather than left out, so a service says what it does with
     * its log from the moment it exists - an absent attribute reads as "-" in the view, a stored
     * `false` as "no".
     */
    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> {
        val withPorts =
            if (configuration.containsKey(PORTS)) {
                configuration
            } else {
                configuration + (PORTS to listOf(mapOf("port" to "$DEFAULT_PORT", "protocol" to DEFAULT_PROTOCOL)))
            }

        return if (withPorts.containsKey(STRUCTURED_LOGGING)) withPorts else withPorts + (STRUCTURED_LOGGING to false)
    }

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        duplicatePorts(configuration) + validateSelectedArtifact(existing, configuration) + validateLinks(existing, configuration)

    /**
     * The option checks each link's shape; what it names is checked here, since the manager is
     * what can look it up. A target has to be a service the tenant can see - the id arrives from
     * the client - of a type the option offers, every ticked group one it exports as of now, and
     * no service may be linked twice: two links to one service would render the same variable
     * names, and one would silently win.
     */
    private fun validateLinks(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val optionErrors = frontendConfiguration.editor.validate(configuration, linksOption)
        if (optionErrors.isNotEmpty()) return optionErrors

        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val links = serviceLinkService.links(configuration, LINKS)

        val duplicates =
            links
                .groupingBy { it.target }
                .eachCount()
                .filterValues { it > 1 }
                .keys
                .map { ErrorMessage(ErrorCodes.DUPLICATE_VALUE, linksOption.attribute, "service ${it.uuid} is linked more than once") }

        val unresolvable =
            links.flatMap { link ->
                val target = serviceService.get(link.target, permissions)
                when {
                    target == null || target.type !in linksOption.targetTypes ->
                        listOf(
                            ErrorMessage(
                                ErrorCodes.INVALID_LINK,
                                linksOption.attribute,
                                "${link.target.uuid} is not a service that can be linked",
                            ),
                        )
                    target.id == existing.id ->
                        listOf(ErrorMessage(ErrorCodes.INVALID_LINK, linksOption.attribute, "${existing.logText()} cannot link to itself"))
                    else -> {
                        val offered =
                            serviceLinkService
                                .groups(target.id, permissions)
                                .orEmpty()
                                .map { it.group.id }
                                .toSet()
                        (link.groups - offered).map {
                            ErrorMessage(
                                ErrorCodes.INVALID_LINK,
                                linksOption.attribute,
                                "${target.logText()} offers no variable group '$it'",
                            )
                        }
                    }
                }
            }

        return duplicates + unresolvable
    }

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
                    "service '${service.name.name}' has no artifact to deploy",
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

    override fun referencedServices(configuration: Map<String, Any>): List<ServiceId> =
        serviceLinkService.referencedServices(configuration, LINKS)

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

        /** Configuration attribute the structured logging switch is stored under. */
        const val STRUCTURED_LOGGING = "structuredLogging"

        /** Configuration attribute the links to other services are stored under. */
        const val LINKS = "links"

        /** Highest port a machine can listen on. */
        const val MAX_PORT = 65535

        /** Where a spring boot application listens unless it was configured otherwise. */
        const val DEFAULT_PORT = 8080

        const val DEFAULT_PROTOCOL = "http"

        /** 512 MiB; a fat jar is large, but an upload past this is a mistake. */
        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024
    }
}
