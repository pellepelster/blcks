package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleFile
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.controller.service.ServiceLinkService
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ArtifactConfigurationOption
import de.solidblocks.cloud.controller.service.model.BooleanConfigurationOption
import de.solidblocks.cloud.controller.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.service.model.DropdownChoice
import de.solidblocks.cloud.controller.service.model.ListConfigurationOption
import de.solidblocks.cloud.controller.service.model.NumberConfigurationOption
import de.solidblocks.cloud.controller.service.model.RangeValidator
import de.solidblocks.cloud.controller.service.model.RequiredValidator
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.validate
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPort
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.ARTIFACT
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.LINKS
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.PORTS
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.PUBLIC
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.STRUCTURED_LOGGING
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.utils.HttpCheck
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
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
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

@Component
class JavaSpringService(
    private val artifactService: ArtifactService,
    private val serverService: ServerService,
    private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val victoriaLogsProperties: VictoriaLogsProperties,
    private val logsTokenMinter: LogsTokenMinter,
    @Lazy private val serviceService: ServiceService,
    @Lazy private val serviceLinkService: ServiceLinkService,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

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
                    ChoiceConfigurationOption.dropdown(
                        "protocol",
                        choices = listOf(DropdownChoice("HTTP", "http"), DropdownChoice("TCP", "tcp")),
                        required = true,
                        title = "Protocol",
                    ),
                    BooleanConfigurationOption(
                        PUBLIC,
                        title = "Public",
                        description =
                            "Serve this port to the world, under the name of the service. " +
                                "A service has one public port or none, and only an http port can be one.",
                    ),
                ),
            title = "Ports",
            description =
                "The port the application listens on. A service declares exactly one for now; " +
                    "the list is what a service that listens on several will grow into.",
            summary = "{port}/{protocol}",
            minItems = 1,
            maxItems = 1,
        )

    private val structuredLoggingOption =
        BooleanConfigurationOption(
            attribute = STRUCTURED_LOGGING,
            title = "Enable structured logging",
            description =
                "Write the application log as ECS json instead of plain text, so the log store keeps " +
                    "the level, logger and stack trace as fields of their own.",
        )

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
                    ConfigurationOptionContainer(
                        id = "network",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Ports",
                        options = listOf(portsOption),
                    ),
                    ConfigurationOptionContainer(
                        id = "logging",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Logging",
                        options = listOf(structuredLoggingOption),
                    ),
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
     * Whatever the application says it listens on. Both protocols on offer are tcp underneath, so
     * both can be forwarded.
     *
     * A port is named after its protocol where that is unambiguous, so the usual single-port
     * service is reached with `--port http` rather than by remembering a number. Where a protocol
     * appears twice the number settles it, and either way `--port 8080` also works.
     */
    override fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceConnectPort> {
        val ports = JavaSpringServiceConfig.from(configuration).ports
        val protocolCounts = ports.groupingBy { it.protocol }.eachCount()

        return ports.map {
            val unique = protocolCounts[it.protocol] == 1
            ServiceConnectPort(
                name = if (unique) it.protocol else "${it.protocol}-${it.port}",
                port = it.port,
                title = "${it.protocol.uppercase()} ${it.port}",
                description = "A port the application listens on.",
            )
        }
    }

    override val supportsHealthCheck = true

    /**
     * Asks every http port of the application for its root, over a forwarded port. Only a 2xx
     * counts as healthy: a 503 from an application that took itself out of service, or a 500 from
     * one that cannot serve, is not a healthy application, and the console shows this result as the
     * health of the application. An application that maps nothing at `/` therefore has to serve a
     * 2xx there; a path to ask for instead is what a deeper check needs, and the editor does not
     * offer one yet.
     *
     * A tcp port is not probed: the forward accepts a local connection whatever listens at the
     * other end, so connecting to it would report every port as healthy. An application that
     * declares no http port therefore reports nothing.
     */
    override fun healthCheck(context: DeploymentHealthContext): HealthStatus {
        val ports = JavaSpringServiceConfig.from(context.configuration).ports.filter { it.protocol == DEFAULT_PROTOCOL }

        if (ports.isEmpty()) {
            logger.info { "${context.deployment.logText()} declares no http port, reporting no health" }
            return HealthStatus.unknown
        }

        val unhealthy =
            ports.filterNot { port ->
                context.checkInterrupted("http probe of port ${port.port}")
                context.forwardPort(port.port) { localPort -> HttpCheck.checkLocal(localPort) }
            }

        return if (unhealthy.isEmpty()) {
            HealthStatus.healthy
        } else {
            logger.info {
                "${context.deployment.logText()} does not answer on port(s) ${unhealthy.joinToString { "${it.port}" }}"
            }
            HealthStatus.unhealthy
        }
    }

    override fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val groupName = ModelConstants.resourceGroupName(deployment)

        val server = deployment.server ?: return ResourceGroup(groupName)

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("deployment ${deployment.id.uuid} references unknown server ${server.id.uuid}")

        val factory = serverResourcesFactoryRegistry.forProvider(view.serverType.provider)
        val machineName = ModelConstants.serverResourceName(deployment.environment, server)
        val machine = factory.lookup(machineName)

        // What the service is reached under, and what publishes it. Three things have to hold:
        // the provider hosts dns (a libvirt deployment is left exactly as it was), the names
        // make a domain, and the service has a public port to serve.
        val httpPort = publicPort(deployment)?.port
        val recordName = ModelConstants.serviceDomainName(deployment)
        val domain = ModelConstants.serviceDomain(deployment, baseConfiguration.rootDomain)
        val dnsRecords =
            if (httpPort == null || recordName == null || domain == null) {
                emptyList()
            } else {
                // lower-cased like the name itself: a zone is named the same however it is written
                factory.dnsRecordResources(
                    baseConfiguration.rootDomain.lowercase(),
                    recordName,
                    machineName,
                    ResourceLabels.deployment(deployment),
                )
            }
        val servedDomain = domain.takeIf { dnsRecords.isNotEmpty() }

        val roles =
            AnsibleRoles(
                machine,
                SecretLookup(SecretType.ServerSshPrivateKey, server.id),
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                AnsibleRoles.DEPLOYMENT_SCOPE,
                // the certificate is issued against a request to the name, so the record has to
                // be there before caddy asks for one
                dependsOn = dnsRecords.toSet(),
            ) {
                val structuredLogging = structuredLogging(deployment)

                listOfNotNull(
                    // The server's own group applies this too, and that is where the machine's
                    // storage belongs. It is applied here as well so the roots are mounted before
                    // the service writes below them: the two groups are reconciled by their own
                    // loops, so ordering only holds inside a group. Applying it twice costs
                    // nothing - the role never reformats a device, and its mount is idempotent.
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    javaServiceRole(deployment, structuredLogging, servedDomain, httpPort),
                    vectorServiceRole(deployment, server.resourceId, structuredLogging),
                )
            }

        return ResourceGroup(groupName, dnsRecords + roles)
    }

    private fun vectorServiceRole(
        deployment: DeploymentEntity,
        serverResourceId: ServerResourceId,
        structuredLogging: Boolean,
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
            // the same id the java_service role names its unit after, so the unit the shipper
            // reads and the unit the role installs cannot drift
            units = listOf("${ModelConstants.serviceResourceName(deployment)}.service"),
            tenantResourceId = service.resourceGroup.tenant.resourceId,
            environmentResourceId = deployment.environment.resourceId,
            serviceResourceId = service.resourceId,
            deploymentResourceId = deployment.resourceId,
            serverResourceId = serverResourceId,
            victoriaLogsUrl = victoriaLogsProperties.effectiveIngestUrl,
            victoriaLogsToken = logsTokenMinter.mint(serverResourceId, tenant, service.resourceGroup.tenant.resourceId),
            dataDir = ModelConstants.deploymentDataDir(StorageType.LOCAL, deployment, StorageConstants.VECTOR_DIRECTORY),
            structuredLogging = structuredLogging,
            // where the machine's own cpu, memory and disk go; null ships none
            victoriaMetricsUrl = victoriaLogsProperties.effectiveMetricsIngestUrl,
        )
    }

    private fun structuredLogging(deployment: DeploymentEntity): Boolean = config(deployment)?.structuredLogging ?: false

    private fun config(deployment: DeploymentEntity): JavaSpringServiceConfig? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return serviceService.getConfiguration(service.id, permissions, deployment.version)?.let(JavaSpringServiceConfig::from)
    }

    /**
     * [domain] and [httpPort] are what the role serves the application under; both are null for a
     * deployment with no name of its own, and then the role installs no web server.
     */
    private fun javaServiceRole(
        deployment: DeploymentEntity,
        structuredLogging: Boolean,
        domain: String?,
        httpPort: Int?,
    ): JavaServiceRole? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)

        val config = config(deployment) ?: return null
        val selected = config.artifact ?: return null

        val artifact = artifactService.get(selected, permissions) ?: return null

        val fileType =
            artifactService.open(artifact)?.use { detectFileType(it) }
                ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")

        val file =
            RoleFile(artifact.filename) {
                artifactService.open(artifact)
                    ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")
            }

        val environment = serviceLinkService.variables(deployment, config.links, permissions)

        return when (fileType) {
            is JavaSpringFileType.Jar ->
                JavaServiceRole(
                    ModelConstants.serviceResourceName(deployment),
                    jar = file,
                    structuredLogging = structuredLogging,
                    environment = environment,
                    domain = domain,
                    port = httpPort ?: DEFAULT_PORT,
                    ssl = !baseConfiguration.sslDisable,
                    acmeEmail = acmeEmail(),
                )
            is JavaSpringFileType.Dist ->
                JavaServiceRole(
                    ModelConstants.serviceResourceName(deployment),
                    zip = file,
                    zipBin = fileType.bin,
                    structuredLogging = structuredLogging,
                    environment = environment,
                    domain = domain,
                    port = httpPort ?: DEFAULT_PORT,
                    ssl = !baseConfiguration.sslDisable,
                    acmeEmail = acmeEmail(),
                )

            is JavaSpringFileType.Error ->
                throw IllegalStateException("'${artifact.filename}' of service '${service.name.name}' ${fileType.message}")
        }
    }

    /**
     * The ACME account the certificates of this installation are issued to - the same address the
     * platform's own certificates use, so a certificate authority has one contact for blcks and
     * not one for each tenant.
     */
    private fun acmeEmail() = "info@${baseConfiguration.rootDomain}"

    /**
     * The port the web server in front of the application serves: the one that is both public and
     * http, or null when the service has none. [validateOnUpdate] refuses a second public port and
     * a public port that is not http, so there is at most one to find.
     */
    fun publicPort(deployment: DeploymentEntity): JavaSpringPort? =
        config(deployment)?.ports?.firstOrNull { it.public && it.protocol == DEFAULT_PROTOCOL }

    /**
     * Where [deployment] is reached, or null while it is reached nowhere.
     *
     * The one definition of the address, read by the api and by [createResourceGroup] alike, so
     * what the console shows cannot drift from what the machine was told to serve:
     *
     * - a public port and a provider that hosts dns: the service's own name, over the scheme this
     *   installation serves (`https`, or `http` where `solidblocks.ssl-disable` is set);
     * - a public port and no dns - a libvirt domain has no public address to publish - the
     *   machine's own address and the port itself;
     * - no public port, or a machine that has not reported an address yet: nothing.
     */
    fun endpointUrl(deployment: DeploymentEntity): String? {
        val port = publicPort(deployment) ?: return null
        val server = deployment.server ?: return null
        val view = serverService.get(server.id, adminPermissions()) ?: return null

        val domain = ModelConstants.serviceDomain(deployment, baseConfiguration.rootDomain)
        if (serverResourcesFactoryRegistry.forProvider(view.serverType.provider).hostsDns && domain != null) {
            return "${baseConfiguration.scheme()}://$domain"
        }

        return view.server.ipAddressV4?.let { "http://$it:${port.port}" }
    }

    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> {
        val withPorts =
            if (configuration.containsKey(PORTS)) {
                configuration
            } else {
                // public: the one port a service is born with is the one the world reaches,
                // so the common case needs no thought
                configuration +
                    (
                        PORTS to
                            JavaSpringServiceConfig.portAttributes(
                                listOf(JavaSpringPort(DEFAULT_PORT, DEFAULT_PROTOCOL, public = true)),
                            )
                    )
            }

        return if (withPorts.containsKey(STRUCTURED_LOGGING)) withPorts else withPorts + (STRUCTURED_LOGGING to false)
    }

    /**
     * Every rule the editor declares, run here as well: the console is one client of the api, not
     * a gate in front of it, so a port of `0` or a protocol of `foo` has to be refused whether it
     * arrives from the form or from a bare `PUT`.
     *
     * The rules across the ports - no port twice, one public port at most - run beside the
     * option's own rather than after them. A list that holds one port too many can also hold a
     * duplicate or a second public port, and the caller is told both at once. A row that is not a
     * port at all is dropped by [JavaSpringServiceConfig] rather than guessed at, so the option
     * reports it and neither of the two reads it.
     */
    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val config = JavaSpringServiceConfig.from(configuration)
        return frontendConfiguration.editor.validate(configuration, portsOption) +
            duplicatePorts(config) + publicPorts(config) +
            validateSelectedArtifact(existing, config) +
            (frontendConfiguration.editor.validate(configuration, linksOption).ifEmpty { validateLinks(existing, config) })
    }

    private fun validateLinks(
        existing: ServiceEntity,
        config: JavaSpringServiceConfig,
    ): List<ErrorMessage> {
        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val links = config.links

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

    override fun validateOnDeploy(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        placement: DeploymentPlacement,
    ): List<ErrorMessage> {
        val config = JavaSpringServiceConfig.from(configuration)
        if (config.artifact == null) {
            return listOf(
                ErrorMessage(
                    ErrorCodes.REQUIRED,
                    artifactOption.attribute,
                    "service '${service.name.name}' has no artifact to deploy",
                ),
            )
        }

        // Where the rollout lands is what makes a link resolvable, so the links are read against
        // the placement here and not when they are saved: a service reaches an environment only
        // through a deployment.
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return validateSelectedArtifact(service, config) +
            serviceLinkService.validatePlacement(service, config.links, placement, linksOption.attribute, permissions)
    }

    /**
     * A service is served under one domain, and one domain reaches one port - so a second public
     * port could never be served, and is refused rather than silently ignored. Only an http port
     * can be public: the web server in front speaks http, and would answer a tcp port as http.
     *
     * The port count refuses a second port of any kind first, so today a caller reading this rule
     * is already being told the list is too long. It is a rule of its own all the same: lifting
     * the count to let a service listen on several ports must not also let two of them be public.
     */
    private fun publicPorts(config: JavaSpringServiceConfig): List<ErrorMessage> {
        val public = config.ports.filter { it.public }

        val tooMany =
            if (public.size > 1) {
                listOf(
                    ErrorMessage(
                        ErrorCodes.DUPLICATE_VALUE,
                        portsOption.attribute,
                        "only one port can be public, and ${public.joinToString { "${it.port}" }} are",
                    ),
                )
            } else {
                emptyList()
            }

        return tooMany +
            public.filterNot { it.protocol == DEFAULT_PROTOCOL }.map {
                ErrorMessage(
                    ErrorCodes.INVALID_VALUE,
                    portsOption.attribute,
                    "port '${it.port}/${it.protocol}' is not http, so it cannot be public",
                )
            }
    }

    /**
     * Like [publicPorts], a rule of its own rather than a consequence of the one-port count. A
     * port is the pair of number and protocol: the same number on http and on tcp is two ports.
     */
    private fun duplicatePorts(config: JavaSpringServiceConfig): List<ErrorMessage> =
        config.ports
            .map { "${it.port}/${it.protocol}" }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .map { ErrorMessage(ErrorCodes.DUPLICATE_VALUE, portsOption.attribute, "port '$it' is listed more than once") }

    private fun validateSelectedArtifact(
        existing: ServiceEntity,
        config: JavaSpringServiceConfig,
    ): List<ErrorMessage> {
        val selected = config.artifact ?: return emptyList()

        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val artifact = artifactService.get(selected, permissions)

        if (artifact == null || artifact.scope != existing.id || artifact.type != ArtifactType.JavaSpringJar) {
            return listOf(
                ErrorMessage(ErrorCodes.UNKNOWN_ARTIFACT, artifactOption.attribute, "'${selected.uuid}' is not a jar of this service"),
            )
        }

        val fileType = artifactService.open(artifact)?.use { detectFileType(it) } ?: return emptyList()

        return when (fileType) {
            is JavaSpringFileType.Jar, is JavaSpringFileType.Dist -> emptyList()
            is JavaSpringFileType.Error ->
                listOf(ErrorMessage(fileType.code, artifactOption.attribute, "'${artifact.filename}' ${fileType.message}"))
        }
    }

    override fun referencedServices(configuration: Map<String, Any>): List<ServiceId> =
        JavaSpringServiceConfig.from(configuration).links.map { it.target }

    override fun referencedArtifacts(configuration: Map<String, Any>): List<ArtifactId> =
        listOfNotNull(JavaSpringServiceConfig.from(configuration).artifact)

    companion object {
        const val TYPE = "java-spring"

        const val MAX_PORT = 65535

        const val DEFAULT_PORT = 8080

        const val DEFAULT_PROTOCOL = "http"

        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024
    }
}
