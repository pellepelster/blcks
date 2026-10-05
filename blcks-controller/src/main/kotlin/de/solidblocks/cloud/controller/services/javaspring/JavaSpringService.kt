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
import de.solidblocks.cloud.ansible.roles.JavaServiceRole.Companion.JAVA_TOOL_OPTIONS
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
import de.solidblocks.cloud.controller.service.model.KeyValueConfigurationOption
import de.solidblocks.cloud.controller.service.model.ListConfigurationOption
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.MetricsUnit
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
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.ENVIRONMENT
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.JMX_EXPORTER
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.LINKS
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.METRICS
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.PORTS
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.PUBLIC
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig.Companion.STRUCTURED_LOGGING
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.utils.HttpCheck
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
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
import java.io.InputStream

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

    private val metricsOption =
        ChoiceConfigurationOption.dropdown(
            METRICS,
            choices = listOf(DropdownChoice("Prometheus JMX exporter", JMX_EXPORTER)),
            title = "JVM metrics",
            description =
                "Export what the java virtual machine is doing - heap, garbage collection, threads and " +
                    "classes - so the metrics tab can draw it. The exporter runs inside the application " +
                    "and answers on the machine itself, where only the shipper reads it.",
        )

    private val environmentOption =
        KeyValueConfigurationOption(
            attribute = ENVIRONMENT,
            keyLabel = "Name",
            valueLabel = "Value",
            title = "Environment variables",
            description =
                "Variables the application starts with, such as SPRING_PROFILES_ACTIVE. " +
                    "Names that start with $LINK_VARIABLE_PREFIX are set by links, and $JAVA_TOOL_OPTIONS by the JVM metrics.",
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
                description = "Your JVM services, tailored to Spring Boot applications.",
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
                        id = "observability",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Observability",
                        options = listOf(structuredLoggingOption, metricsOption),
                    ),
                    ConfigurationOptionContainer(
                        id = "environment",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Environment",
                        options = listOf(environmentOption),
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

    override fun metricCharts(configuration: Map<String, Any>?): List<MetricChartDefinition> {
        if (configuration == null || JavaSpringServiceConfig.from(configuration).metrics != JMX_EXPORTER) {
            return emptyList()
        }

        return listOf(
            MetricChartDefinition(HEAP_CHART, "Heap memory", MetricsUnit.bytes, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition("""avg(jvm_memory_used_bytes${scoped(context, HEAP_AREA)})""", name = USED_LINE),
                    MetricLineDefinition("""avg(jvm_memory_committed_bytes${scoped(context, HEAP_AREA)})""", name = COMMITTED_LINE),
                )
            },
            MetricChartDefinition(NON_HEAP_CHART, "Non-heap memory", MetricsUnit.bytes, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """avg by ($POOL_LABEL) (jvm_memory_pool_used_bytes${scoped(context, NON_HEAP_POOLS)})""",
                        label = POOL_LABEL,
                    ),
                )
            },
            MetricChartDefinition(GC_CHART, "Garbage collection", MetricsUnit.milliseconds_per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(
                        """1000 * avg by ($COLLECTOR_LABEL) """ +
                            """(rate(jvm_gc_collection_seconds_sum${scoped(context)}[${context.window}]))""",
                        label = COLLECTOR_LABEL,
                    ),
                )
            },
            MetricChartDefinition(THREADS_CHART, "Threads", MetricsUnit.count, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition("""avg(jvm_threads_current${scoped(context)})""", name = LIVE_LINE),
                    MetricLineDefinition("""avg(jvm_threads_daemon${scoped(context)})""", name = DAEMON_LINE),
                )
            },
            MetricChartDefinition(CLASSES_CHART, "Loaded classes", MetricsUnit.count, MetricChartStyle.line) { context ->
                listOf(MetricLineDefinition("""avg(jvm_classes_currently_loaded${scoped(context)})""", name = LOADED_LINE))
            },
        )
    }

    private fun scoped(
        context: MetricsQueryContext,
        vararg filters: String,
    ) = (listOf("""server_resource_id="${context.server.id}"""") + filters).joinToString(",", "{", "}")

    override fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val groupName = ModelConstants.resourceGroupName(deployment)

        val server = deployment.server ?: return ResourceGroup(groupName)

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("deployment ${deployment.id.uuid} references unknown server ${server.id.uuid}")

        val factory = serverResourcesFactoryRegistry.forProvider(view.serverType.provider)
        val machineName = ModelConstants.serverResourceName(deployment.environment, server)
        val machine = factory.lookup(machineName)

        val config = config(deployment)

        val httpPort = publicPort(config)?.port
        val recordName = ModelConstants.serviceDomainName(deployment)
        val domain = ModelConstants.serviceDomain(deployment, baseConfiguration.rootDomain)
        val dnsRecords =
            if (httpPort == null || recordName == null || domain == null) {
                emptyList()
            } else {
                factory.dnsRecordResources(
                    baseConfiguration.rootDomain.lowercase(),
                    recordName,
                    machineName,
                    ResourceLabels.deployment(deployment),
                )
            }
        val servedDomain = domain.takeIf { dnsRecords.isNotEmpty() }

        val firewall =
            httpPort?.let {
                factory.firewallResources(
                    ModelConstants.serviceResourceName(deployment),
                    if (servedDomain != null) setOf(HTTP_PORT, HTTPS_PORT) else setOf(it),
                    ResourceLabels.serviceSelector(deployment.environment, deployment.service),
                    ResourceLabels.service(deployment.environment, deployment.service),
                )
            } ?: emptyList()

        val roles =
            AnsibleRoles(
                machine,
                SecretLookup(SecretType.ServerSshPrivateKey, server.id),
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                AnsibleRoles.DEPLOYMENT_SCOPE,
                dependsOn = (dnsRecords + firewall).toSet(),
            ) {
                val structuredLogging = config?.structuredLogging ?: false
                val javaService = javaServiceRole(deployment, config, structuredLogging, servedDomain, httpPort)

                listOfNotNull(
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    javaService,
                    vectorServiceRole(deployment, server.resourceId, structuredLogging, javaService?.metricsUrl),
                )
            }

        return ResourceGroup(groupName, dnsRecords + firewall + roles)
    }

    private fun vectorServiceRole(
        deployment: DeploymentEntity,
        serverResourceId: ServerResourceId,
        structuredLogging: Boolean,
        metricsUrl: String?,
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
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
            victoriaMetricsUrl = victoriaLogsProperties.effectiveMetricsIngestUrl,
            scrapeEndpoints = listOfNotNull(metricsUrl),
        )
    }

    private fun config(deployment: DeploymentEntity): JavaSpringServiceConfig? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return serviceService.getConfiguration(service.id, permissions, deployment.version)?.let(JavaSpringServiceConfig::from)
    }

    private fun javaServiceRole(
        deployment: DeploymentEntity,
        config: JavaSpringServiceConfig?,
        structuredLogging: Boolean,
        domain: String?,
        httpPort: Int?,
    ): JavaServiceRole? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)

        if (config == null) return null
        val selected = config.artifact ?: return null

        val artifact = artifactService.get(selected, permissions) ?: return null

        val fileType =
            fileType(artifact)
                ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")

        val file =
            RoleFile(artifact.filename) {
                artifactService.open(artifact)
                    ?: throw IllegalStateException("artifact ${artifact.id.uuid} of service '${service.name.name}' has no content")
            }

        val environment = config.environment + serviceLinkService.variables(deployment, config.links, permissions)

        val metricsPort =
            if (config.metrics == JMX_EXPORTER && victoriaLogsProperties.effectiveMetricsIngestUrl != null) {
                JavaServiceRole.DEFAULT_METRICS_PORT
            } else {
                null
            }

        return when (fileType) {
            is JavaSpringFileType.Jar ->
                JavaServiceRole(
                    ModelConstants.serviceResourceName(deployment),
                    jar = file,
                    structuredLogging = structuredLogging,
                    metricsPort = metricsPort,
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
                    metricsPort = metricsPort,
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

    private fun acmeEmail() = "info@${baseConfiguration.rootDomain}"

    fun publicPort(deployment: DeploymentEntity): JavaSpringPort? = publicPort(config(deployment))

    private fun publicPort(config: JavaSpringServiceConfig?): JavaSpringPort? =
        config?.ports?.firstOrNull { it.public && it.protocol == DEFAULT_PROTOCOL }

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
                configuration +
                    (
                        PORTS to
                            JavaSpringServiceConfig.portAttributes(
                                listOf(JavaSpringPort(DEFAULT_PORT, DEFAULT_PROTOCOL, public = true)),
                            )
                    )
            }

        val withLogging = if (withPorts.containsKey(STRUCTURED_LOGGING)) withPorts else withPorts + (STRUCTURED_LOGGING to false)

        val withMetrics = if (withLogging.containsKey(METRICS)) withLogging else withLogging + (METRICS to "")

        return if (withMetrics.containsKey(ENVIRONMENT)) withMetrics else withMetrics + (ENVIRONMENT to emptyMap<String, String>())
    }

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val config = JavaSpringServiceConfig.from(configuration)
        return frontendConfiguration.editor.validate(configuration, portsOption) +
            frontendConfiguration.editor.validate(configuration, metricsOption) +
            duplicatePorts(config) + publicPorts(config) + exporterPort(config) +
            validateSelectedArtifact(existing, config) +
            (frontendConfiguration.editor.validate(configuration, environmentOption).ifEmpty { validateEnvironment(config) }) +
            (frontendConfiguration.editor.validate(configuration, linksOption).ifEmpty { validateLinks(existing, config) })
    }

    private fun validateEnvironment(config: JavaSpringServiceConfig): List<ErrorMessage> =
        config.environment.entries.mapNotNull { (name, value) ->
            when {
                !name.matches(JavaServiceRole.VARIABLE_NAME) ->
                    ErrorMessage(
                        ErrorCodes.PATTERN,
                        ENVIRONMENT,
                        "'$name' is not an environment variable name: letters, digits and '_', not starting with a digit",
                    )
                name == JAVA_TOOL_OPTIONS ->
                    ErrorMessage(ErrorCodes.INVALID_VALUE, ENVIRONMENT, "'$name' is set by the JVM metrics and cannot be declared")
                name.startsWith(LINK_VARIABLE_PREFIX) ->
                    ErrorMessage(
                        ErrorCodes.INVALID_VALUE,
                        ENVIRONMENT,
                        "'$name' starts with '$LINK_VARIABLE_PREFIX', which is what links set",
                    )
                value.contains('\n') -> ErrorMessage(ErrorCodes.INVALID_VALUE, ENVIRONMENT, "the value of '$name' spans lines")
                else -> null
            }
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
                .map { target ->
                    val name = serviceService.get(target, permissions)?.name?.name
                    val service = if (name != null) "service '$name'" else "the selected service"
                    ErrorMessage(ErrorCodes.DUPLICATE_VALUE, linksOption.attribute, "$service is linked more than once")
                }

        val unresolvable =
            links.flatMap { link ->
                val target = serviceService.get(link.target, permissions)
                when {
                    target == null || target.type !in linksOption.targetTypes ->
                        listOf(
                            ErrorMessage(
                                ErrorCodes.INVALID_LINK,
                                linksOption.attribute,
                                if (target == null) {
                                    "the selected service does not exist in this account"
                                } else {
                                    "service '${target.name.name}' is of a type that cannot be linked"
                                },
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

        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return validateSelectedArtifact(service, config) +
            serviceLinkService.validatePlacement(service, config.links, placement, linksOption.attribute, permissions)
    }

    private fun exporterPort(config: JavaSpringServiceConfig): List<ErrorMessage> =
        if (config.metrics != JMX_EXPORTER) {
            emptyList()
        } else {
            config.ports.filter { it.port == JavaServiceRole.DEFAULT_METRICS_PORT }.map {
                ErrorMessage(
                    ErrorCodes.INVALID_VALUE,
                    portsOption.attribute,
                    "port ${it.port} is where the JVM metrics exporter answers, so the application cannot listen on it",
                )
            }
        }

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
                ErrorMessage(ErrorCodes.UNKNOWN_ARTIFACT, artifactOption.attribute, "the selected file is not a jar of this service"),
            )
        }

        return when (val fileType = fileType(artifact) ?: return emptyList()) {
            is JavaSpringFileType.Jar, is JavaSpringFileType.Dist -> emptyList()
            is JavaSpringFileType.Error ->
                listOf(ErrorMessage(fileType.code, artifactOption.attribute, "'${artifact.filename}' ${fileType.message}"))
        }
    }

    override fun inspectArtifact(
        type: ArtifactType<*>,
        filename: String,
        content: InputStream,
    ): ArtifactInspection? {
        if (type != ArtifactType.JavaSpringJar) return null

        val fileType = detectFileType(content)
        if (fileType is JavaSpringFileType.Error) throw IllegalArgumentException("'$filename' ${fileType.message}")
        return fileType.toInspection()
    }

    private fun fileType(artifact: ArtifactEntity): JavaSpringFileType? {
        artifact.inspection?.let { return it.toFileType() }

        val detected = artifactService.open(artifact)?.use { detectFileType(it) } ?: return null
        detected.toInspection()?.let { artifactService.recordInspection(artifact, it) }
        return detected
    }

    override fun referencedServices(configuration: Map<String, Any>): List<ServiceId> =
        JavaSpringServiceConfig.from(configuration).links.map { it.target }

    override fun referencedArtifacts(configuration: Map<String, Any>): List<ArtifactId> =
        listOfNotNull(JavaSpringServiceConfig.from(configuration).artifact)

    companion object {
        const val TYPE = "java-spring"

        const val LINK_VARIABLE_PREFIX = "${ModelConstants.LINK_VARIABLE_PREFIX}_"

        const val MAX_PORT = 65535

        const val DEFAULT_PORT = 8080

        const val HTTP_PORT = 80

        const val HTTPS_PORT = 443

        const val DEFAULT_PROTOCOL = "http"

        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024

        const val HEAP_CHART = "java-spring-heap"
        const val NON_HEAP_CHART = "java-spring-non-heap"
        const val GC_CHART = "java-spring-gc"
        const val THREADS_CHART = "java-spring-threads"
        const val CLASSES_CHART = "java-spring-classes"

        const val USED_LINE = "used"
        const val COMMITTED_LINE = "committed"
        const val LIVE_LINE = "live"
        const val DAEMON_LINE = "daemon"
        const val LOADED_LINE = "loaded"

        const val POOL_LABEL = "pool"

        const val COLLECTOR_LABEL = "gc"

        const val HEAP_AREA = """area="heap""""

        const val NON_HEAP_POOLS = """pool=~"Metaspace|Compressed Class Space|CodeHeap.*""""
    }
}
