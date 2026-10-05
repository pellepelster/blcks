package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.cloud.ansible.roles.PgbackrestRetention
import de.solidblocks.cloud.ansible.roles.PgbackrestS3Config
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorFileFormat
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.ensureLookup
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
import de.solidblocks.cloud.controller.service.model.NumberConfigurationOption
import de.solidblocks.cloud.controller.service.model.RangeValidator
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
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.BACKUP_RETENTION_DAYS
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.DATABASES
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.MAX_DATABASES
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.NAME
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.READ
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.RETENTION_RANGE
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.USERS
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.VERSION
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig.Companion.WRITE
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.secrets.SecretType.ServicePostgresqlUserPassword
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.aws.s3.AwsS3BucketLookup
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
    private val finalBackupCheck: PostgresqlFinalBackupCheck,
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
            description = "The PostgreSQL major version.",
        )

    private val versionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            title = "Version",
            description = "The PostgreSQL major version.",
            readonly = true,
        )

    private val backupRetentionOption =
        NumberConfigurationOption(
            BACKUP_RETENTION_DAYS,
            required = true,
            title = "Recovery window (days)",
            description =
                "How far back a restore of this instance may reach in days.",
            validators =
                listOf(
                    RequiredValidator(),
                    RangeValidator(min = RETENTION_RANGE.first, max = RETENTION_RANGE.last),
                ),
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
                        validators = listOf(RequiredValidator(), identifierValidator("database user")),
                    ),
                    BooleanConfigurationOption(
                        ADMIN,
                        title = "Admin",
                        description = "May create and drop tables, and read and write all of them.",
                    ),
                    BooleanConfigurationOption(READ, title = "Read", description = "May read all tables."),
                    BooleanConfigurationOption(WRITE, title = "Write", description = "May insert, update and delete rows."),
                ),
            title = "Database users",
            description =
                "The database users that may reach this database. Each database always gets its admin user as well.",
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
                "Each database is owned by a role with the " +
                    "same name. A database that is removed here stays on the instance until it is manually deleted. " +
                    "An instance holds at most $MAX_DATABASES databases.",
            summary = "{$NAME}",
            lists = listOf(usersOption),
            maxItems = MAX_DATABASES,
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
                        description = "Initial configuration for the PostgreSQL instance",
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
                description = "Managed PostgreSQL services, backups included",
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
                        description = "Databases and database users for this instance.",
                        options = listOf(databasesOption),
                    ),
                    ConfigurationOptionContainer(
                        id = BACKUPS_SECTION,
                        type = ConfigurationOptionContainerType.vertical,
                        title = "Backups",
                        description =
                            "The instance is automatically backed up to encrypted object storage.",
                        options = listOf(backupRetentionOption),
                    ),
                ),
            ),
        )

    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> {
        val withVersion =
            if (configuration.containsKey(VERSION)) configuration else configuration + (VERSION to "$DEFAULT_VERSION")

        val withDatabases =
            if (withVersion.containsKey(DATABASES)) withVersion else withVersion + (DATABASES to emptyList<Any>())

        return if (withDatabases.containsKey(BACKUP_RETENTION_DAYS)) {
            withDatabases
        } else {
            withDatabases + (BACKUP_RETENTION_DAYS to "${PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS}")
        }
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
        val retentionErrors =
            frontendConfiguration.editor.validate(defaultConfiguration(configuration), backupRetentionOption)
        if (retentionErrors.isNotEmpty()) return retentionErrors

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
                            "database user '$it' is listed twice for database '${database.name}'",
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

    override fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ): List<SecretType<ServiceEnvironmentId>> =
        listOf(SecretType.ServicePostgresqlSuperuserPassword) +
            PostgresqlStandaloneServiceConfig.from(configuration).roleNames().map { ServicePostgresqlUserPassword(it) }

    override fun beforeDeploy(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        secrets(serviceEnvironment, configuration)
            .filter { secretService.get(it, serviceEnvironment.id) == null }
            .forEach { secretService.create(it, serviceEnvironment.id, RandomSecrets.urlSafeToken()) }
    }

    fun rolePassword(
        deployment: DeploymentEntity,
        role: String,
    ): String? = deploymentSecret(deployment, ServicePostgresqlUserPassword(role))

    fun password(deployment: DeploymentEntity): String? = deploymentSecret(deployment, SecretType.ServicePostgresqlSuperuserPassword)

    private fun deploymentSecret(
        deployment: DeploymentEntity,
        type: SecretType<ServiceEnvironmentId>,
    ): String? = deploymentSecret(deployment, serviceEnvironment(deployment).id, type)

    private fun deploymentSecret(
        deployment: DeploymentEntity,
        serviceEnvironmentId: ServiceEnvironmentId,
        type: SecretType<ServiceEnvironmentId>,
    ): String? = deploymentSecretService.secret(deployment.id, type, serviceEnvironmentId)

    private fun secretLookup(
        deployment: DeploymentEntity,
        serviceEnvironmentId: ServiceEnvironmentId,
        type: SecretType<ServiceEnvironmentId>,
    ): SecretLookup<ServiceEnvironmentId> = deploymentSecretService.lookup(deployment.id, type, serviceEnvironmentId)

    private fun serviceEnvironment(deployment: DeploymentEntity): ServiceEnvironmentEntity =
        serviceEnvironmentsRepository.get(deployment.service.id, deployment.environment.id, adminPermissions())
            ?: throw IllegalStateException("${deployment.logText()} has no service environment")

    override fun metricCharts(configuration: Map<String, Any>?): List<MetricChartDefinition> =
        listOf(
            MetricChartDefinition(CONNECTIONS_CHART, "Connections", MetricsUnit.count, MetricChartStyle.line) { context ->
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
                        ServiceLinkVariable(
                            HOST_VARIABLE,
                            "The address of the machine the instance runs on, on the private network of the environment where the provider has one.",
                        ),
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
        val linked =
            serverService.get(server.id, adminPermissions())?.server
                ?: throw IllegalStateException("${deployment.logText()} has no server to link to")
        val host =
            reachedAt(linked)
                ?: throw IllegalStateException("${deployment.logText()} has no address to link to yet")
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

    override fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ) = listOf(
        ServiceConnectPort(
            name = "postgresql",
            port = PORT,
            title = "PostgreSQL",
            description = "The port the instance listens on.",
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
                .lookup(ModelConstants.serverResourceName(deployment.environment, server))

        val config = config(deployment)
        val serviceEnvironmentId = serviceEnvironment(deployment).id

        val roles =
            AnsibleRoles(
                machine,
                SecretLookup(SecretType.ServerSshPrivateKey, server.id),
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                AnsibleRoles.DEPLOYMENT_SCOPE,
                holdsData = true,
            ) {
                val postgres = postgresRole(it, deployment, serviceEnvironmentId, config)

                listOfNotNull(
                    StorageRole(it.ensureDataVolumeDevice(machine)),
                    postgres,
                    vectorServiceRole(deployment, server.resourceId, postgres),
                )
            }

        val sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, server.id)
        val instance =
            PostgresqlInstance(
                machine,
                sshPrivateKey,
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                SUPERUSER,
                secretLookup(deployment, serviceEnvironmentId, SecretType.ServicePostgresqlSuperuserPassword),
                PORT,
            )

        return ResourceGroup(groupName, listOf(roles) + contents(deployment, serviceEnvironmentId, config, instance, roles))
    }

    private fun contents(
        deployment: DeploymentEntity,
        serviceEnvironmentId: ServiceEnvironmentId,
        config: PostgresqlStandaloneServiceConfig,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ): List<BaseInfrastructureResource<*>> {
        val allRoles = mutableMapOf<String, PostgresqlUser>()

        fun role(name: String) = allRoles.getOrPut(name) { postgresqlUser(deployment, serviceEnvironmentId, name, instance, roles) }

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
        serviceEnvironmentId: ServiceEnvironmentId,
        name: String,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ) = PostgresqlUser(name, secretLookup(deployment, serviceEnvironmentId, ServicePostgresqlUserPassword(name)), instance, setOf(roles))

    private fun postgresRole(
        context: ProvisionerLookupContext,
        deployment: DeploymentEntity,
        serviceEnvironmentId: ServiceEnvironmentId,
        config: PostgresqlStandaloneServiceConfig,
    ): PostgresStandaloneRole {
        val password =
            deploymentSecret(deployment, serviceEnvironmentId, SecretType.ServicePostgresqlSuperuserPassword)
                ?: throw IllegalStateException("${deployment.logText()} has no superuser password")

        val version = config.version

        return PostgresStandaloneRole(
            id = ModelConstants.postgresInstanceResourceName(deployment),
            baseDataDir = ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY),
            dataMount = ModelConstants.storageRoot(StorageType.VOLUME),
            password = password,
            port = PORT,
            version = version,
            exporterPort =
                victoriaLogsProperties.effectiveMetricsIngestUrl?.let {
                    PostgresStandaloneRole.DEFAULT_EXPORTER_PORT
                },
            pgbackrest = pgbackrestConfig(context, deployment, config),
        )
    }

    private fun pgbackrestConfig(
        context: ProvisionerLookupContext,
        deployment: DeploymentEntity,
        config: PostgresqlStandaloneServiceConfig,
    ): PgbackrestS3Config {
        val environment = deployment.environment

        val repository =
            environmentAwsCredentials(environment)
                ?: throw IllegalStateException(
                    "${environment.logText()} has no encrypted object storage, so ${deployment.logText()} has nowhere to back up to",
                )

        val bucket = context.ensureLookup(AwsS3BucketLookup(ModelConstants.environmentResourceName(environment)))

        return PgbackrestS3Config(
            bucket = bucket.name,
            key = repository.key,
            keySecret = repository.keySecret,
            cipherPass = repository.cipherPass,
            region = awsConfiguration.region,
            repoPath = ModelConstants.pgbackrestRepositoryPath(deployment, config.version),
            retention = PgbackrestRetention(config.backupRetentionDays),
        )
    }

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
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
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
            victoriaMetricsUrl = victoriaLogsProperties.effectiveMetricsIngestUrl,
            scrapeEndpoints = listOfNotNull(postgres.metricsUrl),
        )
    }

    override fun deletionHold(deployment: DeploymentEntity) = finalBackupCheck.decide(deployment)

    override val supportsHealthCheck = true

    override fun healthCheck(context: DeploymentHealthContext): HealthStatus {
        val serviceEnvironment = serviceEnvironment(context.deployment)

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

    private fun healthProbeUrl(localPort: Int) =
        "jdbc:postgresql://localhost:$localPort/$MAINTENANCE_DATABASE" +
            "?connectTimeout=$PROBE_TIMEOUT_SECONDS&socketTimeout=$PROBE_TIMEOUT_SECONDS&loginTimeout=$PROBE_TIMEOUT_SECONDS"

    override val supportsSecretRotation = true

    override val supportsTakeout = true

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

        const val BACKUPS_SECTION = "backups"

        val RESERVED_NAMES = setOf(SUPERUSER, "postgres", "template0", "template1")

        const val INSTANCE_STEP = "instance"

        val SUPPORTED_VERSIONS = listOf(16, 17, 18)

        val DEFAULT_VERSION = SUPPORTED_VERSIONS.max()

        const val PORT = 5432

        const val SUPERUSER = "rds"

        fun reachedAt(server: BaseServerEntity): String? = (server as? EnvironmentServerEntity)?.privateIp ?: server.ipAddressV4

        const val MAINTENANCE_DATABASE = "postgres"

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
        "a $kind name starts with a lowercase letter and continues with lowercase letters, digits, underscores or hyphens",
    )

private fun List<String>.duplicates() = groupingBy { it }.eachCount().filterValues { it > 1 }.keys
