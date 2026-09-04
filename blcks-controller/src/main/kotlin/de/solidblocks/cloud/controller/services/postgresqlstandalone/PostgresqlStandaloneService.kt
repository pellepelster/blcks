package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.cloud.ansible.roles.PgbackrestS3Config
import de.solidblocks.cloud.ansible.roles.PostgresExporterRole
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorFileFormat
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.deployment.DeploymentSecretService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.BooleanConfigurationOption
import de.solidblocks.cloud.controller.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.DropdownChoice
import de.solidblocks.cloud.controller.service.model.ListConfigurationOption
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricLineDefinition
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.MetricsUnit
import de.solidblocks.cloud.controller.service.model.RegexValidator
import de.solidblocks.cloud.controller.service.model.RequiredValidator
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariable
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.validate
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.ADMIN
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.DATABASES
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.NAME
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.READ
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.USERS
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.VERSION
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.WRITE
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.secrets.SecretType.ServicePostgresqlUserPassword
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.postgresql.PostgresqlInstance
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabase
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrant
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsProperties
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.net.URLEncoder
import java.sql.DriverManager

@Component
class PostgresqlStandaloneService(
    private val serverService: ServerService,
    private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    private val secretService: SecretService,
    private val deploymentSecretService: DeploymentSecretService,
    private val victoriaLogsProperties: VictoriaLogsProperties,
    private val logsTokenMinter: LogsTokenMinter,
    private val postgresqlDump: PostgresqlDump,
    private val awsConfiguration: SolidblocksAwsConfiguration,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    @Lazy private val serviceService: ServiceService,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

    override val type = TYPE

    private val versionChoices = SUPPORTED_VERSIONS.map { DropdownChoice("PostgreSQL $it", "$it") }

    private val createVersionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            required = true,
            title = "Version",
            description = "The PostgreSQL major version this instance runs. It cannot be changed afterwards.",
        )

    private val versionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            title = "Version",
            description = "The PostgreSQL major version this instance runs; chosen on create.",
            readonly = true,
        )

    private val usersOption =
        ListConfigurationOption(
            attribute = USERS,
            options =
                listOf(
                    TextConfigurationOption(
                        NAME,
                        required = true,
                        title = "Name",
                        validators = listOf(RequiredValidator(), identifierValidator("user")),
                    ),
                    BooleanConfigurationOption(
                        ADMIN,
                        title = "Admin",
                        description = "May create and drop tables, and read and write all of them.",
                    ),
                    BooleanConfigurationOption(READ, title = "Read", description = "May read all tables."),
                    BooleanConfigurationOption(WRITE, title = "Write", description = "May insert, update and delete rows."),
                ),
            title = "Users",
            description =
                "The users that may reach this database. A user that is removed here keeps the " +
                    "permissions it was given until they are taken away on the instance.",
            summary = "{$NAME}",
        )

    private val databasesOption =
        ListConfigurationOption(
            attribute = DATABASES,
            options =
                listOf(
                    TextConfigurationOption(
                        NAME,
                        required = true,
                        title = "Name",
                        validators = listOf(RequiredValidator(), identifierValidator("database")),
                    ),
                ),
            title = "Databases",
            description =
                "The databases this instance holds. Each database is owned by a role with the " +
                    "same name. A database that is removed here stays on the instance.",
            summary = "{$NAME}",
            lists = listOf(usersOption),
        )

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "PostgreSQL",
                listOf(
                    ConfigurationWizardStep(
                        id = INSTANCE_STEP,
                        title = "Instance",
                        description = "The version is fixed for the life of the instance.",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = INSTANCE_STEP,
                                    type = ConfigurationOptionContainerType.vertical,
                                    options = listOf(createVersionOption),
                                ),
                            ),
                    ),
                ),
                description = "PostgreSQL databases, installed and kept running",
            ),
            ServiceFrontendConfigurationEditor(
                "PostgreSQL",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options =
                            listOf(
                                TextConfigurationOption("name", title = "Name", readonly = true),
                                versionOption,
                            ),
                    ),
                    ConfigurationOptionContainer(
                        id = CONTENTS_SECTION,
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Databases",
                        description = "What the instance holds, and who may use it.",
                        options = listOf(databasesOption),
                    ),
                ),
            ),
        )

    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> {
        val withVersion =
            if (configuration.containsKey(VERSION)) configuration else configuration + (VERSION to "$DEFAULT_VERSION")

        return if (withVersion.containsKey(DATABASES)) withVersion else withVersion + (DATABASES to emptyList<Any>())
    }

    override fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> =
        if (stepId == INSTANCE_STEP) {
            frontendConfiguration.create.validate(attributes, createVersionOption)
        } else {
            emptyList()
        }

    // The version first, on its own: the contents check parses the document, and a document whose
    // version is not one of ours is reported as that rather than failing the parse.
    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        frontendConfiguration.create.validate(configuration, createVersionOption).ifEmpty { validateContents(configuration) }

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val versionErrors = frontendConfiguration.editor.validate(configuration, versionOption)
        if (versionErrors.isNotEmpty()) return versionErrors

        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val stored = serviceService.getConfiguration(existing.id, permissions).orEmpty()

        val current = PostgresqlStandaloneServiceConfig.from(stored).version
        val posted = PostgresqlStandaloneServiceConfig.from(configuration).version
        if (current == posted) return validateContents(configuration)

        return listOf(
            ErrorMessage(
                ErrorCodes.IMMUTABLE,
                versionOption.attribute,
                "the version of '${existing.name.name}' is '$current' and cannot be changed",
            ),
        )
    }

    private fun validateContents(configuration: Map<String, Any>): List<ErrorMessage> {
        val optionErrors = frontendConfiguration.editor.validate(configuration, databasesOption)
        if (optionErrors.isNotEmpty()) return optionErrors

        val databases = PostgresqlStandaloneServiceConfig.from(configuration).databases

        val duplicateDatabases =
            databases
                .map { it.name }
                .duplicates()
                .map { ErrorMessage(ErrorCodes.DUPLICATE_VALUE, databasesOption.attribute, "database '$it' is listed twice") }

        val duplicateUsers =
            databases.flatMap { database ->
                database.users
                    .map { it.name }
                    .duplicates()
                    .map {
                        ErrorMessage(
                            ErrorCodes.DUPLICATE_VALUE,
                            databasesOption.attribute,
                            "user '$it' is listed twice for database '${database.name}'",
                        )
                    }
            }

        val adminUsers = databases.map { PostgresqlStandaloneServiceConfig.adminUser(it.name) }.toSet()
        val namedAfterAnAdminUser =
            (databases.map { it.name } + databases.flatMap { database -> database.users.map { it.name } })
                .filter { it in adminUsers }
                .distinct()
                .map {
                    ErrorMessage(
                        ErrorCodes.DUPLICATE_VALUE,
                        databasesOption.attribute,
                        "'$it' is the admin user a database of this instance is given, so it cannot be named here",
                    )
                }

        val names = databases.map { it.name }.toSet()
        val usersNamedAfterADatabase =
            databases
                .flatMap { it.users }
                .map { it.name }
                .filter { it in names }
                .distinct()
                .map {
                    ErrorMessage(
                        ErrorCodes.DUPLICATE_VALUE,
                        databasesOption.attribute,
                        "'$it' is the name of a database, so it is already the name of that database's owner",
                    )
                }

        val reserved =
            (databases.map { it.name } + databases.flatMap { database -> database.users.map { it.name } })
                .filter { it in RESERVED_NAMES }
                .distinct()
                .map { ErrorMessage(ErrorCodes.REJECTED, databasesOption.attribute, "'$it' is reserved by the instance itself") }

        return duplicateDatabases + duplicateUsers + usersNamedAfterADatabase + namedAfterAnAdminUser + reserved
    }

    /**
     * What this environment's instance runs with: its superuser password, and one password per
     * login role the configuration names.
     *
     * The set of role passwords follows the configuration, so it is the configuration of the
     * version being deployed that decides which ones a deployment mints and pins - a role added
     * later belongs to the version that added it, and to no rollout before that one.
     *
     * The instances of two environments are two clusters with two sets of roles, so none of these
     * is shared between them.
     */
    override fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ): List<SecretType<ServiceEnvironmentId>> =
        listOf(SecretType.ServicePostgresqlSuperuserPassword) +
            PostgresqlStandaloneServiceConfig.from(configuration).roleNames().map { ServicePostgresqlUserPassword(it) }

    /**
     * Refuses an environment that cannot back up, then mints the secrets that are not there yet.
     *
     * Every deployment of the pair runs this, and only the first has anything to create - a
     * redeployment and a replacement machine both have to come up with the password the clients
     * already hold. A role added to the configuration later gets its password on the deployment
     * that rolls the change out, which is also when the instance learns about the role.
     *
     * The repository is checked here and not only where the roles are built, because this runs in
     * the transaction that creates the deployment: the deploy request is refused with a validation
     * error and leaves no deployment behind, instead of a rollout that boots a machine and only
     * then finds it has nowhere to back up to.
     */
    override fun beforeDeploy(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        requireRepository(serviceEnvironment.environment)

        secrets(serviceEnvironment, configuration)
            .filter { secretService.get(it, serviceEnvironment.id) == null }
            .forEach { secretService.create(it, serviceEnvironment.id, RandomSecrets.urlSafeToken()) }
    }

    /**
     * The password of [role] as [deployment] rolled it out, and not whichever generation is active.
     *
     * Every password of this type is read through a deployment, because every reader of one is
     * about a rollout: what the instance was given, what a client of that instance can connect
     * with, what the console shows beside it. A rotation mints a generation the running instance
     * has never been told, and it is the deployment of the next configuration version that gives
     * it one - so reading the newest generation here would hand out a password that does not open
     * the cluster it names.
     */
    fun rolePassword(
        deployment: DeploymentEntity,
        role: String,
    ): String? = deploymentSecret(deployment, ServicePostgresqlUserPassword(role))

    /** The superuser password as [deployment] rolled it out; see [rolePassword]. */
    fun password(deployment: DeploymentEntity): String? = deploymentSecret(deployment, SecretType.ServicePostgresqlSuperuserPassword)

    private fun deploymentSecret(
        deployment: DeploymentEntity,
        type: SecretType<ServiceEnvironmentId>,
    ): String? = deploymentSecretService.secret(deployment.id, type, serviceEnvironment(deployment).id)

    /** The lookup a resource of [deployment] names [type] with, pinned the same way. */
    private fun secretLookup(
        deployment: DeploymentEntity,
        type: SecretType<ServiceEnvironmentId>,
    ): SecretLookup<ServiceEnvironmentId> = deploymentSecretService.lookup(deployment.id, type, serviceEnvironment(deployment).id)

    /**
     * The pair a deployment belongs to, which is the scope its passwords are kept under. Always
     * there for a deployment: the deployment that created it created the pair first.
     */
    private fun serviceEnvironment(deployment: DeploymentEntity): ServiceEnvironmentEntity =
        serviceEnvironmentsRepository.get(deployment.service.id, deployment.environment.id, adminPermissions())
            ?: throw IllegalStateException("${deployment.logText()} has no service environment")

    private fun postgresExporterRole(deployment: DeploymentEntity): PostgresExporterRole? {
        if (victoriaLogsProperties.effectiveMetricsIngestUrl == null) return null

        val password = password(deployment) ?: return null
        val encoded = URLEncoder.encode(password, Charsets.UTF_8)

        return PostgresExporterRole("postgresql://$SUPERUSER:$encoded@localhost:$PORT/postgres?sslmode=disable")
    }

    override fun metricCharts(): List<MetricChartDefinition> =
        listOf(
            MetricChartDefinition(CONNECTIONS_CHART, "Connections", MetricsUnit.count, MetricChartStyle.line) { context ->
                // averaged, not summed: the shipper labels a reading with the deployment that
                // installed it, so a machine carries the same reading once per deployment it has
                // run and summing them counts one database's backends twice
                listOf(MetricLineDefinition("""avg by (datname) (${METRIC_PREFIX}numbackends${scoped(context)})""", label = DATABASE_LABEL))
            },
            MetricChartDefinition(TRANSACTIONS_CHART, "Transactions", MetricsUnit.per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(rate("${METRIC_PREFIX}xact_commit", context), name = "committed"),
                    MetricLineDefinition(rate("${METRIC_PREFIX}xact_rollback", context), name = "rolled back"),
                )
            },
            MetricChartDefinition(CACHE_CHART, "Cache hit ratio", MetricsUnit.percent, MetricChartStyle.line) { context ->
                val hits = rate("${METRIC_PREFIX}blks_hit", context)
                val reads = rate("${METRIC_PREFIX}blks_read", context)
                listOf(MetricLineDefinition("100 * $hits / clamp_min($hits + $reads, 1)", name = "from cache"))
            },
            // What track_io_timing buys: how long the disk took, not only how often it was
            // asked. Time spent per second rather than per block - pg_stat_database counts the
            // blocks it read but not the ones it wrote, so per block would only be answerable
            // for half of it, and two halves in different units are not one chart.
            MetricChartDefinition(IO_TIME_CHART, "I/O wait", MetricsUnit.milliseconds_per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(rate("${METRIC_PREFIX}blk_read_time", context), name = "reading"),
                    MetricLineDefinition(rate("${METRIC_PREFIX}blk_write_time", context), name = "writing"),
                )
            },
            MetricChartDefinition(ROWS_CHART, "Rows", MetricsUnit.per_second, MetricChartStyle.line) { context ->
                listOf(
                    MetricLineDefinition(rate("${METRIC_PREFIX}tup_fetched", context), name = "fetched"),
                    MetricLineDefinition(rate("${METRIC_PREFIX}tup_inserted", context), name = "inserted"),
                    MetricLineDefinition(rate("${METRIC_PREFIX}tup_updated", context), name = "updated"),
                    MetricLineDefinition(rate("${METRIC_PREFIX}tup_deleted", context), name = "deleted"),
                )
            },
            MetricChartDefinition(DEADLOCKS_CHART, "Deadlocks", MetricsUnit.per_second, MetricChartStyle.line) { context ->
                listOf(MetricLineDefinition(rate("${METRIC_PREFIX}deadlocks", context), name = "deadlocks"))
            },
            MetricChartDefinition(TEMP_FILES_CHART, "Temporary files", MetricsUnit.per_second, MetricChartStyle.line) { context ->
                listOf(MetricLineDefinition(rate("${METRIC_PREFIX}temp_files", context), name = "written"))
            },
        )

    private fun scoped(context: MetricsQueryContext) = """{server_resource_id="${context.server.id}",datname!~"${TEMPLATE_DATABASES}"}"""

    /**
     * The instance's rate of [name] over every database it holds. Averaged per database before
     * they are added up: a machine carries the same reading once per deployment it has run - the
     * shipper labels each with the deployment that installed it - and summing those would count
     * one database's rate as many times as the service has been rolled out.
     */
    private fun rate(
        name: String,
        context: MetricsQueryContext,
    ) = """sum(avg by (datname) (rate($name${scoped(context)}[${context.window}])))"""

    override fun linkVariableGroups(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceLinkVariableGroup> =
        listOf(
            ServiceLinkVariableGroup(
                id = CONNECTION_GROUP,
                title = "Connection",
                description = "Where the instance listens.",
                segment = null,
                variables =
                    listOf(
                        ServiceLinkVariable(HOST_VARIABLE, "The address of the machine the instance runs on."),
                        ServiceLinkVariable(PORT_VARIABLE, "The port the instance listens on."),
                    ),
            ),
            ServiceLinkVariableGroup(
                id = ADMIN_GROUP,
                title = "Superuser",
                description = "The account blcks makes databases and roles with. It may do anything on the instance.",
                segment = ADMIN_SEGMENT,
                variables =
                    listOf(
                        ServiceLinkVariable(USER_VARIABLE, "The name of the superuser."),
                        ServiceLinkVariable(PASSWORD_VARIABLE, "The password of the superuser.", secret = true),
                    ),
            ),
        ) +
            PostgresqlStandaloneServiceConfig.from(configuration).databases.map { database ->
                ServiceLinkVariableGroup(
                    id = databaseGroupId(database.name),
                    title = "Database '${database.name}'",
                    description = "The database and its admin user, which may do anything inside it.",
                    segment = database.name,
                    variables =
                        listOf(
                            ServiceLinkVariable(DATABASE_VARIABLE, "The name of the database."),
                            ServiceLinkVariable(USER_VARIABLE, "The admin user of the database."),
                            ServiceLinkVariable(PASSWORD_VARIABLE, "The password of the admin user.", secret = true),
                        ),
                )
            }

    override fun linkVariableValues(
        deployment: DeploymentEntity,
        configuration: Map<String, Any>,
    ): Map<String, Map<String, String>> {
        val service = deployment.service
        val server =
            deployment.server
                ?: throw IllegalStateException("${deployment.logText()} has no server to link to")
        val host =
            serverService.get(server.id, adminPermissions())?.server?.ipAddressV4
                ?: throw IllegalStateException("${deployment.logText()} has no address to link to yet")
        // The linked instance is the one in this deployment's environment, so the credentials
        // handed over are that environment's - a service linked in staging never learns the
        // production password.
        val password =
            password(deployment)
                ?: throw IllegalStateException("${deployment.logText()} has no superuser password")

        val databases =
            PostgresqlStandaloneServiceConfig.from(configuration).databases.associate { database ->
                val admin = PostgresqlStandaloneServiceConfig.adminUser(database.name)
                val adminPassword =
                    rolePassword(deployment, admin)
                        ?: throw IllegalStateException("${deployment.logText()} has no password for '$admin'")
                databaseGroupId(database.name) to
                    mapOf(
                        DATABASE_VARIABLE to database.name,
                        USER_VARIABLE to admin,
                        PASSWORD_VARIABLE to adminPassword,
                    )
            }

        return mapOf(
            CONNECTION_GROUP to mapOf(HOST_VARIABLE to host, PORT_VARIABLE to PORT.toString()),
            ADMIN_GROUP to mapOf(USER_VARIABLE to SUPERUSER, PASSWORD_VARIABLE to password),
        ) + databases
    }

    /**
     * The instance listens on one port, the same one [CONNECTION_GROUP] publishes to a linked
     * service - so a tunnel and a link name the same number, from the same constant.
     */
    override fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ) = listOf(
        ServiceConnectPort(
            name = "postgresql",
            port = PORT,
            title = "PostgreSQL",
            description = "The port the instance listens on. Connect a psql or any postgres client to it.",
        ),
    )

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
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                AnsibleRoles.DEPLOYMENT_SCOPE,
            ) {
                val postgres = postgresRole(deployment, version(deployment))

                val exporter = postgresExporterRole(deployment)

                listOfNotNull(
                    // The server's own group applies this too, and that is where the machine's
                    // storage belongs. It is applied here as well so the roots are mounted before
                    // the cluster is initialised below them: the two groups are reconciled by
                    // their own loops, so ordering only holds inside a group. Applying it twice
                    // costs nothing - the role never reformats a device, and its mount is
                    // idempotent - and initialising a cluster on an unmounted root would lose it
                    // with the machine.
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    postgres,
                    exporter,
                    vectorServiceRole(deployment, server.resourceId, postgres, exporter),
                )
            }

        val sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, server.id)
        val instance =
            PostgresqlInstance(
                machine,
                sshPrivateKey,
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                SUPERUSER,
                secretLookup(deployment, SecretType.ServicePostgresqlSuperuserPassword),
                PORT,
            )

        return ResourceGroup(groupName, listOf(roles) + contents(deployment, instance, roles))
    }

    private fun contents(
        deployment: DeploymentEntity,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ): List<BaseInfrastructureResource<*>> {
        val config = config(deployment)

        val allRoles = mutableMapOf<String, PostgresqlUser>()

        fun role(name: String) = allRoles.getOrPut(name) { postgresqlUser(deployment, name, instance, roles) }

        val grants = mutableListOf<PostgresqlDatabaseGrant>()
        val databases =
            config.databases.map { database ->
                val owner = role(database.name)
                val resource = PostgresqlDatabase(database.name, owner, instance, setOf(roles))

                grants.add(
                    PostgresqlDatabaseGrant(
                        role(PostgresqlStandaloneServiceConfig.adminUser(database.name)),
                        resource,
                        admin = true,
                        read = true,
                        write = true,
                        instance,
                        setOf(roles),
                    ),
                )

                database.users.forEach { user ->
                    grants.add(
                        PostgresqlDatabaseGrant(
                            role(user.name),
                            resource,
                            user.admin,
                            user.read,
                            user.write,
                            instance,
                            setOf(roles),
                        ),
                    )
                }

                resource
            }

        return allRoles.values + databases + grants
    }

    private fun postgresqlUser(
        deployment: DeploymentEntity,
        name: String,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ) = PostgresqlUser(name, secretLookup(deployment, ServicePostgresqlUserPassword(name)), instance, setOf(roles))

    private fun postgresRole(
        deployment: DeploymentEntity,
        version: Int,
    ): PostgresStandaloneRole {
        val password =
            password(deployment)
                ?: throw IllegalStateException("${deployment.logText()} has no superuser password")

        return PostgresStandaloneRole(
            id = ModelConstants.postgresInstanceId(deployment),
            baseDataDir = ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY),
            password = password,
            port = PORT,
            version = version,
            pgbackrest = pgbackrestConfig(deployment, version),
        )
    }

    /**
     * Where the instance backs up to. Every instance of this type has one; see [requireRepository].
     *
     * The repository is the environment's own bucket, written with the environment's own IAM user
     * - the key provisioned together with that bucket, and never the account credential the
     * controller creates buckets with, which has no business on a tenant's machine. The key and
     * the passphrase are read per environment, because one environment's backups are not
     * another's: a repository is only as separate as the credential that reaches it.
     *
     * Throws when the environment has no bucket writer or no passphrase - a repository is
     * encrypted or it is not written, so a missing passphrase is as fatal as a missing bucket.
     * The deploy request that created this deployment was refused for the same reason, so a throw
     * here is a repository the environment lost between that request and this rollout: the apply
     * fails and the instance keeps the configuration it has, which still backs up.
     *
     * The path inside the bucket follows the tenant tree a machine's storage follows, so the
     * instances sharing this bucket never write into each other's repository and a restore onto a
     * replacement machine finds the repository the old one wrote. [version] is the last segment,
     * because a backup restores only into the major version it was taken from - which the tenant
     * tree the rest of the storage layout is filed by does not say. See
     * [ModelConstants.pgbackrestRepositoryPath]. The role files the repository one segment below
     * that, under a digest of the passphrase, so a rotated environment backup encryption key
     * starts a repository of its own instead of colliding with one it cannot read.
     */
    private fun pgbackrestConfig(
        deployment: DeploymentEntity,
        version: Int,
    ): PgbackrestS3Config {
        val environment = deployment.environment

        val repository =
            environmentAwsCredentials(environment)
                ?: throw IllegalStateException(
                    "${environment.logText()} has no encrypted object storage, so ${deployment.logText()} has nowhere to back up to",
                )

        return PgbackrestS3Config(
            bucket = ModelConstants.bucketName(environment),
            key = repository.key,
            keySecret = repository.keySecret,
            cipherPass = repository.cipherPass,
            region = awsConfiguration.region,
            repoPath = ModelConstants.pgbackrestRepositoryPath(deployment, version),
        )
    }

    /**
     * Refuses the deploy when [environment] has nothing to back up to.
     *
     * An instance of this type always backs up. A database deployed without a repository holds
     * the only copy of its data and gives a restore nothing to read, and blcks would have no way
     * to say so afterwards: the machine carries no pgBackRest, so every later read of its backups
     * fails on the missing command rather than on the missing repository. A deployment that never
     * happens is the one outcome a tenant can still act on.
     *
     * The bucket and its writer are provisioned with the environment, so this is an installation
     * with no aws provider registered rather than a request that got something wrong - which is
     * why the error is a manager's own refusal and names no field.
     */
    private fun requireRepository(environment: EnvironmentEntityReference) {
        if (environmentAwsCredentials(environment) != null) {
            logger.error { "no environment Aws credentials found ${environment.logText()}" }
            return
        }

        throw ValidationErrorsException(
            listOf(
                ErrorMessage(
                    ErrorCodes.REJECTED,
                    "",
                    "environment '${environment.name.name}' has no backup storage yet, wait a few moments until the environment is settled and try again",
                ),
            ),
        )
    }

    /**
     * What reaches the environment's repository, or null when one of the three is missing. The
     * bucket writer is provisioned with the bucket, so an installation with no aws provider has
     * neither; the passphrase is minted with the environment, because a repository is encrypted or
     * it is not written.
     */
    private fun environmentAwsCredentials(environment: EnvironmentEntityReference): RepositoryCredentials? {
        val key = secretService.get(SecretType.EnvironmentAwsAccessKeyId, environment.id) ?: return null
        val keySecret = secretService.get(SecretType.EnvironmentAwsSecretAccessKey, environment.id) ?: return null
        val cipherPass = secretService.get(SecretType.EnvironmentBackupEncryptionKey, environment.id) ?: return null

        return RepositoryCredentials(key, keySecret, cipherPass)
    }

    private data class RepositoryCredentials(
        val key: String,
        val keySecret: String,
        val cipherPass: String,
    )

    private fun vectorServiceRole(
        deployment: DeploymentEntity,
        serverResourceId: ServerResourceId,
        postgres: PostgresStandaloneRole,
        exporter: PostgresExporterRole?,
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
            // the role's own id, not one rebuilt from the service: the unit the shipper reads
            // and the unit the role installs cannot be allowed to drift
            units = listOf(unitName(postgres.id, postgres.version)),
            logFiles = listOf("${postgres.logDir}/*.json"),
            logFilesFormat = VectorFileFormat.postgres_json,
            logFilesGroup = LOG_GROUP,
            tenantResourceId = service.resourceGroup.tenant.resourceId,
            environmentResourceId = deployment.environment.resourceId,
            serviceResourceId = service.resourceId,
            deploymentResourceId = deployment.resourceId,
            serverResourceId = serverResourceId,
            victoriaLogsUrl = victoriaLogsProperties.effectiveIngestUrl,
            victoriaLogsToken = logsTokenMinter.mint(serverResourceId, tenant, service.resourceGroup.tenant.resourceId),
            dataDir = ModelConstants.deploymentDataDir(StorageType.LOCAL, deployment, StorageConstants.VECTOR_DIRECTORY),
            structuredLogging = false,
            // where the machine's own cpu, memory and disk go; null ships none
            victoriaMetricsUrl = victoriaLogsProperties.effectiveMetricsIngestUrl,
            scrapeEndpoints = listOfNotNull(exporter?.metricsUrl),
        )
    }

    override val supportsHealthCheck = true

    /**
     * Connects to the instance over a forwarded port and asks it for a row. A cluster that
     * completes the handshake, authenticates the superuser and answers a query is running - which
     * a port that accepts a connection does not say, because the forward accepts one whatever
     * listens at the other end.
     *
     * An instance with no superuser password reports nothing rather than unhealthy: the secret
     * went missing, and that is not a fault of the cluster.
     */
    override fun healthCheck(context: DeploymentHealthContext): HealthStatus {
        val serviceEnvironment = serviceEnvironment(context.deployment)

        // Through the context, so the probe uses the generation this deployment rolled out with:
        // a rotated password belongs to the deployment that will roll it out, and logging in with
        // it here would report a running instance broken for holding the one it was given.
        val password =
            context.secret(SecretType.ServicePostgresqlSuperuserPassword, serviceEnvironment.id) ?: run {
                logger.info { "${serviceEnvironment.logText()} has no superuser password, reporting no health" }
                return HealthStatus.unknown
            }

        context.checkInterrupted("postgresql health check")

        return context.forwardPort(PORT) { localPort ->
            DriverManager.getConnection(healthProbeUrl(localPort), SUPERUSER, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.queryTimeout = PROBE_TIMEOUT_SECONDS
                    statement.executeQuery("select 1").use { rows ->
                        if (rows.next()) HealthStatus.healthy else HealthStatus.unhealthy
                    }
                }
            }
        }
    }

    /**
     * The timeouts are in the url, not in `DriverManager`, whose login timeout is global to the
     * jvm. A probe that hangs holds the job, and the job holds the rollout that supersedes it.
     */
    private fun healthProbeUrl(localPort: Int) =
        "jdbc:postgresql://localhost:$localPort/$MAINTENANCE_DATABASE" +
            "?connectTimeout=$PROBE_TIMEOUT_SECONDS&socketTimeout=$PROBE_TIMEOUT_SECONDS&loginTimeout=$PROBE_TIMEOUT_SECONDS"

    override val supportsTakeout = true

    /**
     * The export needs the superuser password to ask the cluster what there is to dump; the dumps
     * themselves are authenticated by the machine. Reading the secret stays here, where the rest of
     * this service's secrets are read.
     */
    override fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ) {
        val password =
            password(deployment)
                ?: throw IllegalStateException("${deployment.logText()} has no superuser password")

        postgresqlDump.createTakeout(deployment, version(deployment), password, zip)
    }

    private fun version(deployment: DeploymentEntity): Int = config(deployment).version

    private fun config(deployment: DeploymentEntity): PostgresqlStandaloneServiceConfig {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return PostgresqlStandaloneServiceConfig.from(
            serviceService.getConfiguration(service.id, permissions, deployment.version).orEmpty(),
        )
    }

    companion object {
        const val TYPE = "postgresql-standalone"

        const val CONTENTS_SECTION = "contents"

        val RESERVED_NAMES = setOf(SUPERUSER, "postgres", "template0", "template1")

        const val INSTANCE_STEP = "instance"

        val SUPPORTED_VERSIONS = listOf(16, 17, 18)

        val DEFAULT_VERSION = SUPPORTED_VERSIONS.max()

        const val PORT = 5432

        const val SUPERUSER = "rds"

        /** The database the cluster keeps for itself, which is where a probe and a dump connect. */
        const val MAINTENANCE_DATABASE = "postgres"

        /** What a probe of a running cluster takes; see the note on [DeploymentHealthContext]. */
        const val PROBE_TIMEOUT_SECONDS = 5

        const val CONNECTIONS_CHART = "postgresql-connections"
        const val TRANSACTIONS_CHART = "postgresql-transactions"
        const val CACHE_CHART = "postgresql-cache"
        const val IO_TIME_CHART = "postgresql-io-time"
        const val ROWS_CHART = "postgresql-rows"
        const val DEADLOCKS_CHART = "postgresql-deadlocks"
        const val TEMP_FILES_CHART = "postgresql-temp-files"

        const val METRIC_PREFIX = "pg_stat_database_"

        const val DATABASE_LABEL = "datname"

        const val TEMPLATE_DATABASES = "template.*"

        const val CONNECTION_GROUP = "connection"
        const val ADMIN_GROUP = "admin"
        const val ADMIN_SEGMENT = "ADMIN"
        const val HOST_VARIABLE = "HOST"
        const val PORT_VARIABLE = "PORT"
        const val USER_VARIABLE = "USER"
        const val PASSWORD_VARIABLE = "PASSWORD"
        const val DATABASE_VARIABLE = "DATABASE"

        fun databaseGroupId(database: String) = "database:$database"

        const val LOG_GROUP = "postgres"

        fun unitName(
            instanceId: String,
            version: Int,
        ) = "postgresql@$version-$instanceId.service"
    }
}

private fun identifierValidator(kind: String) =
    RegexValidator(
        "[a-z][a-z0-9_-]{0,62}",
        "a $kind name starts with a lowercase letter and continues with lowercase letters, digits, underscores or dashes",
    )

private fun List<String>.duplicates() = groupingBy { it }.eachCount().filterValues { it > 1 }.keys
