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

    /**
     * Not required, so nothing selected is the empty value and installs no exporter at all. A
     * dropdown rather than a switch: a second way of exporting can be added as a further choice.
     */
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

    /**
     * Free names, so the keys are not declared: what a Spring Boot application reads is up to
     * the application. [validateEnvironment] holds the names to what the unit can carry and keeps
     * the ones the platform writes itself out.
     */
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
                    // logging and metrics in one container: both say what the machine reports
                    // about the application rather than how it runs
                    ConfigurationOptionContainer(
                        id = "observability",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Observability",
                        options = listOf(structuredLoggingOption, metricsOption),
                    ),
                    // before the links: both end up in the one environment file of the unit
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

    /**
     * Whatever the application says it listens on. Both protocols are tcp underneath, so both can
     * be forwarded.
     *
     * A port is named after its protocol where that is unambiguous, so `--port http` reaches the
     * usual single-port service. Where a protocol appears twice the number settles it, and
     * `--port 8080` always works.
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
     * counts as healthy, so an application that maps nothing at `/` has to serve a 2xx there, and
     * one that redirects away from `/` is not healthy either. The editor offers no other path to
     * ask for yet.
     *
     * A tcp port is not probed: the forward accepts a local connection whatever listens at the
     * other end. An application with no http port reports nothing.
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

    /**
     * What the java virtual machine of this deployment is doing, beside what its machine is doing.
     *
     * Only for a deployment that runs the exporter: the readings come from an agent the service
     * has to ask for, and a chart that can never fill says less than no chart at all. A null
     * [configuration] asks what the type offers in general, which is nothing of its own - whether
     * there is anything to draw is a question about one deployment.
     *
     * Every query averages. The shipper labels a reading with the deployment that installed it, so
     * a server holds one reading per deployment it has run and a window over a redeployment would
     * otherwise answer twice. The series are those of the Prometheus JMX exporter.
     */
    override fun metricCharts(configuration: Map<String, Any>?): List<MetricChartDefinition> {
        if (configuration == null || JavaSpringServiceConfig.from(configuration).metrics != JMX_EXPORTER) {
            return emptyList()
        }

        return listOf(
            MetricChartDefinition(HEAP_CHART, "Heap memory", MetricsUnit.bytes, MetricChartStyle.line) { context ->
                // committed beside used: what the application holds says little without how much
                // the machine has already given it, which is what it grows into before it grows
                listOf(
                    MetricLineDefinition("""avg(jvm_memory_used_bytes${scoped(context, HEAP_AREA)})""", name = USED_LINE),
                    MetricLineDefinition("""avg(jvm_memory_committed_bytes${scoped(context, HEAP_AREA)})""", name = COMMITTED_LINE),
                )
            },
            MetricChartDefinition(NON_HEAP_CHART, "Non-heap memory", MetricsUnit.bytes, MetricChartStyle.line) { context ->
                // A line per pool, and the pools named rather than the heap ones excluded: what a
                // heap pool is called depends on the collector the application runs, while these
                // four are the same whichever it is.
                listOf(
                    MetricLineDefinition(
                        """avg by ($POOL_LABEL) (jvm_memory_pool_used_bytes${scoped(context, NON_HEAP_POOLS)})""",
                        label = POOL_LABEL,
                    ),
                )
            },
            MetricChartDefinition(GC_CHART, "Garbage collection", MetricsUnit.milliseconds_per_second, MetricChartStyle.line) { context ->
                // How much of every second the collector took, per collector: a young collection
                // and an old one are different problems with different answers. The exporter
                // counts seconds, and the chart reads milliseconds.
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

    /**
     * The selector of a reading of this deployment's machine, with whatever else names the reading
     * asked for. Written here rather than taken from [MetricsQueryContext.of], which carries the
     * server alone and cannot be added to.
     */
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

        // read once: the roles below and the port are all views of the same configuration
        val config = config(deployment)

        // What the service is reached under, and what publishes it. Three things have to hold:
        // the provider hosts dns, the names make a domain, and the service has a public port.
        val httpPort = publicPort(config)?.port
        val recordName = ModelConstants.serviceDomainName(deployment)
        val domain = ModelConstants.serviceDomain(deployment, baseConfiguration.rootDomain)
        val dnsRecords =
            if (httpPort == null || recordName == null || domain == null) {
                emptyList()
            } else {
                // lower-cased like the name: a zone is named the same however it is written
                factory.dnsRecordResources(
                    baseConfiguration.rootDomain.lowercase(),
                    recordName,
                    machineName,
                    ResourceLabels.deployment(deployment),
                )
            }
        val servedDomain = domain.takeIf { dnsRecords.isNotEmpty() }

        // What the world may reach beside ssh: caddy's 80 and 443 when it serves the domain, the
        // port itself when the service is reached by address (see [endpointUrl]), nothing without
        // a public port. Named and labeled after the service, not the deployment, so a redeploy
        // takes the firewall over instead of making a second one.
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
                // the record has to be there before caddy asks for a certificate, and port 80
                // open for the challenge
                dependsOn = (dnsRecords + firewall).toSet(),
            ) {
                val structuredLogging = config?.structuredLogging ?: false
                val javaService = javaServiceRole(deployment, config, structuredLogging, servedDomain, httpPort)

                listOfNotNull(
                    // The server's own group applies this too, but each group is reconciled by
                    // its own loop, so ordering holds inside a group only. Applied here as well,
                    // so the roots are mounted before the service writes below them. The role is
                    // idempotent, so applying it twice costs nothing.
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    javaService,
                    // the shipper reads whatever the application exports, and the application is
                    // what says where: one url, from the role that installed the exporter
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
            // the id the java_service role names its unit after, so the two cannot drift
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
            // where the server's own cpu, memory and disk go; null ships none
            victoriaMetricsUrl = victoriaLogsProperties.effectiveMetricsIngestUrl,
            // the exporter of the application, read beside the readings of the machine; empty
            // when no exporter runs, and the shipper then scrapes nothing
            scrapeEndpoints = listOfNotNull(metricsUrl),
        )
    }

    private fun config(deployment: DeploymentEntity): JavaSpringServiceConfig? {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return serviceService.getConfiguration(service.id, permissions, deployment.version)?.let(JavaSpringServiceConfig::from)
    }

    /**
     * [config] is the configuration the build read; null for a service that has none yet, and
     * the role is then not installed. [domain] and [httpPort] are what the role serves the
     * application under. Both null for a deployment with no name of its own, and the role then
     * installs no web server.
     */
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

        // The tenant's own variables first, what the links hand over on top: a link wins the
        // name. The two never share one, since [validateEnvironment] refuses the link prefix,
        // so the order states the intent rather than settling a case.
        val environment = config.environment + serviceLinkService.variables(deployment, config.links, permissions)

        // No exporter when nothing on this installation collects metrics: nobody would read what
        // it answers, and the agent would sit in the application for nothing.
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

    /**
     * The ACME account the certificates of this installation are issued to. The same address the
     * platform's own certificates use, so a certificate authority has one contact for blcks.
     */
    private fun acmeEmail() = "info@${baseConfiguration.rootDomain}"

    /**
     * The port the web server in front of the application serves: the public http one, or null.
     * [validateOnUpdate] refuses a second public port and a public port that is not http.
     */
    fun publicPort(deployment: DeploymentEntity): JavaSpringPort? = publicPort(config(deployment))

    /** [publicPort] over a configuration already read, so a build reads it one time. */
    private fun publicPort(config: JavaSpringServiceConfig?): JavaSpringPort? =
        config?.ports?.firstOrNull { it.public && it.protocol == DEFAULT_PROTOCOL }

    /**
     * Where [deployment] is reached, or null while it is reached nowhere. The one definition of the
     * address, read by the api and by [createResourceGroup], so the console cannot drift from what
     * the server serves:
     *
     * - a public port and a provider that hosts dns: the service's own name, over the scheme this
     *   installation serves (`https`, or `http` where `solidblocks.ssl-disable` is set);
     * - a public port and no dns: the server's own address and the port itself;
     * - no public port, or a server with no address yet: nothing.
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
                // public: the port a service is born with is the one the world reaches
                configuration +
                    (
                        PORTS to
                            JavaSpringServiceConfig.portAttributes(
                                listOf(JavaSpringPort(DEFAULT_PORT, DEFAULT_PROTOCOL, public = true)),
                            )
                    )
            }

        val withLogging = if (withPorts.containsKey(STRUCTURED_LOGGING)) withPorts else withPorts + (STRUCTURED_LOGGING to false)

        // nothing selected: a service is born exporting nothing, and the exporter is asked for
        val withMetrics = if (withLogging.containsKey(METRICS)) withLogging else withLogging + (METRICS to "")

        // no variables: stated empty rather than left out, like the rest
        return if (withMetrics.containsKey(ENVIRONMENT)) withMetrics else withMetrics + (ENVIRONMENT to emptyMap<String, String>())
    }

    /**
     * Every rule the editor declares, run here as well: the console is a client of the api, not a
     * gate in front of it, so a port of `0` arriving from a bare `PUT` is refused too.
     *
     * The rules across the ports - no port twice, one public port at most - run beside the
     * option's own, so a caller is told about both at once. A row that is not a port is dropped by
     * [JavaSpringServiceConfig], so the option reports it and neither rule reads it.
     */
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

    /**
     * What the environment file of the unit can carry, and what it must not: a name that is not
     * one refuses the whole file and the service does not start, a value that spans lines is two
     * lines, [JAVA_TOOL_OPTIONS] is what attaches the exporter, and the [LINK_VARIABLE_PREFIX]
     * names are what links hand over. Refused here rather than at the deployment, so the
     * reader is told about the variable while editing it.
     */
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
                    // named where the service is found; the reader picked it by its name, not by its id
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

        // A service reaches an environment only through a deployment, so the links are read
        // against the placement here rather than when they are saved.
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return validateSelectedArtifact(service, config) +
            serviceLinkService.validatePlacement(service, config.links, placement, linksOption.attribute, permissions)
    }

    /**
     * The exporter listens on the machine beside the application, so the two cannot share a port.
     * Reported here rather than left to the role: the reader is told which port to move while the
     * editor is open, instead of the deployment failing when it is applied.
     */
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

    /**
     * A service is served under one domain, and one domain reaches one port, so a second public
     * port is refused rather than ignored. Only an http port can be public: the web server in
     * front speaks http.
     *
     * A rule of its own, although the port count refuses a second port of any kind first: raising
     * that count must not also allow two public ports.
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
     * Like [publicPorts], a rule of its own and not a consequence of the one-port count. A port is
     * the pair of number and protocol, so the same number on http and on tcp is two ports.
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
                ErrorMessage(ErrorCodes.UNKNOWN_ARTIFACT, artifactOption.attribute, "the selected file is not a jar of this service"),
            )
        }

        return when (val fileType = fileType(artifact) ?: return emptyList()) {
            is JavaSpringFileType.Jar, is JavaSpringFileType.Dist -> emptyList()
            is JavaSpringFileType.Error ->
                listOf(ErrorMessage(fileType.code, artifactOption.attribute, "'${artifact.filename}' ${fileType.message}"))
        }
    }

    /**
     * Reads what an upload is, once, so [createResourceGroup] and [validateOnUpdate] find it on the
     * row instead of in the blob. An archive the role could not start is refused here, at upload,
     * with the message a selection of it used to get.
     */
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

    /**
     * What [artifact] is, from its row. A row stored before [inspectArtifact] existed has nothing
     * there: the bytes are read once and what they are is recorded, so the next reader finds it on
     * the row. Null when the artifact has no content on this storage.
     */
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

        /**
         * What a variable a link hands over starts with, underscore included; a tenant variable
         * may not, so the two sets never share a name.
         */
        const val LINK_VARIABLE_PREFIX = "${ModelConstants.LINK_VARIABLE_PREFIX}_"

        const val MAX_PORT = 65535

        const val DEFAULT_PORT = 8080

        /** Where caddy answers in front of a public port: the acme challenge and the redirect. */
        const val HTTP_PORT = 80

        /** Where caddy serves a public port with tls. */
        const val HTTPS_PORT = 443

        const val DEFAULT_PROTOCOL = "http"

        const val MAX_JAR_SIZE_BYTES = 512L * 1024 * 1024

        // --- the charts of the java virtual machine, and what names their lines ---------------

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

        /** What the exporter calls the memory pool a reading is about. */
        const val POOL_LABEL = "pool"

        /** What the exporter calls the collector a reading is about. */
        const val COLLECTOR_LABEL = "gc"

        /** The half of the memory the objects of the application are in. */
        const val HEAP_AREA = """area="heap""""

        /**
         * The pools that are not the heap: the class metadata and the compiled code the machine
         * keeps beside the objects. Named rather than the heap pools excluded, because what a heap
         * pool is called depends on the collector, and these four do not.
         */
        const val NON_HEAP_POOLS = """pool=~"Metaspace|Compressed Class Space|CodeHeap.*""""
    }
}
