package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorFileFormat
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.service.model.BooleanConfigurationOption
import de.solidblocks.cloud.backend.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.DropdownChoice
import de.solidblocks.cloud.backend.service.model.ListConfigurationOption
import de.solidblocks.cloud.backend.service.model.RegexValidator
import de.solidblocks.cloud.backend.service.model.RequiredValidator
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.ServiceLinkVariable
import de.solidblocks.cloud.backend.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.validate
import de.solidblocks.cloud.backend.service.model.valueOf
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.secrets.SecretType.ServicePostgresqlUserPassword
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
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/**
 * A standalone PostgreSQL instance, run by the `postgres_standalone` role on the deployment's own
 * machine. A service of this type is its name and its major version, and neither can be changed
 * afterwards: the cluster's data directory is `<base>/<instance>/<version>`, and a major version
 * is not something a running cluster can be moved to by rewriting a variable.
 *
 * The instance is named after the service's resource id, so it survives a replacement machine -
 * and so does the superuser password, which belongs to the service rather than to one rollout of
 * it (see [SecretType.ServicePostgresqlPassword]).
 */
@Component
class PostgresqlStandaloneService(
    private val serverService: ServerService,
    private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    private val secretService: SecretService,
    private val victoriaLogsProperties: VictoriaLogsProperties,
    private val logsTokenMinter: LogsTokenMinter,
    // lazy: it collects all managers, this one included
    @Lazy private val serviceService: ServiceService,
) : ServiceManager {
    override val type = TYPE

    private val versionChoices = SUPPORTED_VERSIONS.map { DropdownChoice("PostgreSQL $it", "$it") }

    /**
     * The version as the create wizard asks for it. A separate instance from [versionOption]
     * although both carry the same attribute: `valueOf` and `validate` resolve an option by
     * identity, and readonly is a property of the instance - one option shared between wizard and
     * editor would render the wizard's dropdown disabled.
     */
    private val createVersionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            required = true,
            title = "Version",
            description = "The PostgreSQL major version this instance runs. It cannot be changed afterwards.",
        )

    /** The same version, shown back by the editor; changing it is refused (see [validateOnUpdate]). */
    private val versionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            title = "Version",
            description = "The PostgreSQL major version this instance runs; chosen on create.",
            readonly = true,
        )

    /**
     * The roles a database may be reached by, and what each of them may do. Nested in the
     * database rather than listed beside it, because that is the relationship: a user is given
     * access *to a database*, and saying so twice - once in the user, once in a rule checking it
     * against the other list - is what the nesting removes.
     *
     * The three permissions are independent, and admin carries read and write with it.
     *
     * A name may appear under more than one database. A PostgreSQL role is cluster-wide, so that
     * is one role with one password, holding a grant on each database it appears under.
     */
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

    /**
     * The databases the instance holds, each carrying its own users. A list of objects rather
     * than of names: a database will grow attributes of its own - an encoding, a set of
     * extensions - and each of those is then one more sub-option here rather than a second list
     * to keep in step with this one.
     *
     * Each database is owned by a login role of the same name, created with it.
     */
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
            // the registry's standard "General" step (required name), then the one thing that
            // has to be decided before the instance exists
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
                        // both readonly: the name and the version are what the instance is, and
                        // both are decided on create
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

    /**
     * A create that named no version gets the newest supported one, so a service says which
     * version it runs from the moment it exists - the role's own default is not consulted, since
     * the version is part of the path the data lives at.
     */
    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> {
        val withVersion =
            if (configuration.containsKey(VERSION)) configuration else configuration + (VERSION to "$DEFAULT_VERSION")

        // Seeded empty rather than left out, so an instance says from the moment it exists that it
        // holds no databases yet - an absent attribute reads as "-" in the view, an empty list as
        // a list with nothing in it.
        return if (withVersion.containsKey(DATABASES)) withVersion else withVersion + (DATABASES to emptyList<Any>())
    }

    /**
     * The wizard's own step, checked as the user leaves it rather than only on submit. Its
     * attributes are the step's inputs, flat - which is where this option sits in the wizard's
     * json too, so the same read works on both.
     */
    override fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> =
        if (stepId == INSTANCE_STEP) {
            frontendConfiguration.create.validate(attributes, createVersionOption)
        } else {
            emptyList()
        }

    /** [defaultConfiguration] has run, so there is always a version here - it only has to be one we install. */
    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = frontendConfiguration.create.validate(configuration, createVersionOption) + validateContents(configuration)

    /**
     * The version is chosen on create and stays. The typed endpoint carries no version at all and
     * the editor renders it readonly, but an update merges whatever is posted over the stored
     * document - so this is the lock that holds, whichever way in a caller found.
     */
    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)
        val stored = serviceService.getConfiguration(existing.id, permissions).orEmpty()

        val current = version(stored)
        val posted = version(configuration)
        if (current == posted) return validateContents(configuration)

        return listOf(
            ErrorMessage(
                ErrorCodes.IMMUTABLE,
                versionOption.attribute,
                "the version of '${existing.name.name}' is '$current' and cannot be changed",
            ),
        )
    }

    /**
     * What the option cannot state for itself: every rule here is about how two entries relate,
     * or about a name the instance has already given to something else.
     *
     * A name is checked against the roles as a whole rather than per list, because a database and
     * a user both become a login role and postgres has one namespace for those.
     */
    private fun validateContents(configuration: Map<String, Any>): List<ErrorMessage> {
        val optionErrors = frontendConfiguration.editor.validate(configuration, databasesOption)
        if (optionErrors.isNotEmpty()) return optionErrors

        val databases = databases(configuration)

        val duplicateDatabases =
            databases
                .map { it.name }
                .duplicates()
                .map { ErrorMessage(ErrorCodes.DUPLICATE_VALUE, databasesOption.attribute, "database '$it' is listed twice") }

        // Within one database, because a name repeated across databases is one role with a grant
        // on each - which is what a cluster-wide role can be.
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

        // A database's owner carries the database's name, so a user of that name would be the
        // owner rather than a user with a grant.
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

        return duplicateDatabases + duplicateUsers + usersNamedAfterADatabase + reserved
    }

    /**
     * The password the role sets on the superuser, created inside the creating transaction so the
     * service row and the credential its clients need commit together.
     */
    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        secretService.create(SecretType.ServicePostgresqlPassword, service.id, RandomSecrets.urlSafeToken())
        createMissingRolePasswords(service, configuration)
    }

    /**
     * The password of every role the configuration now names. In the updating transaction, so a
     * service never carries a database or a user whose credential is not stored beside it - the
     * provisioner reads that password when it creates the role, and would have nothing to set.
     *
     * A role that was taken out of the configuration keeps its password. Neither the role nor its
     * database is dropped, so throwing the credential away would only make what is still on the
     * instance unreachable.
     */
    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) = createMissingRolePasswords(service, configuration).map { ActivityLogMessage("password created for postgresql role '$it'") }

    private fun createMissingRolePasswords(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<String> =
        roleNames(configuration)
            .filter { secretService.get(ServicePostgresqlUserPassword(it), service.id) == null }
            .onEach { secretService.create(ServicePostgresqlUserPassword(it), service.id, RandomSecrets.urlSafeToken()) }

    /**
     * Every login role the instance holds beside the superuser: one per database, which owns it,
     * and one per configured user.
     */
    private fun roleNames(configuration: Map<String, Any>) =
        databases(configuration).flatMap { database -> listOf(database.name) + database.users.map { it.name } }.distinct()

    /** The databases the configuration names, each with its users, in the order it names them. */
    fun databases(configuration: Map<String, Any?>): List<PostgresqlDatabaseConfiguration> =
        frontendConfiguration.editor
            .valueOf(configuration, databasesOption)
            .orEmpty()
            .mapNotNull { item ->
                val name = (item[NAME] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PostgresqlDatabaseConfiguration(name, users(item))
            }

    /** The users nested in one stored database entry. */
    @Suppress("UNCHECKED_CAST")
    private fun users(database: Map<String, Any?>): List<PostgresqlDatabaseUserConfiguration> =
        (database[USERS] as? List<Map<String, Any?>>)
            .orEmpty()
            .mapNotNull { item ->
                val name = (item[NAME] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PostgresqlDatabaseUserConfiguration(name, item[ADMIN] == true, item[READ] == true, item[WRITE] == true)
            }

    /** The password of one role, or null for a role no create or update has minted one for. */
    fun rolePassword(
        id: ServiceId,
        role: String,
    ): String? = secretService.get(ServicePostgresqlUserPassword(role), id)

    /** The superuser password, or null for a service created before there was one to create. */
    fun password(id: ServiceId): String? = secretService.get(SecretType.ServicePostgresqlPassword, id)

    /**
     * Nothing can be installed without the password the role sets, and a service whose secret went
     * missing would otherwise fail on the machine rather than here.
     */
    override fun validateOnDeploy(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        if (password(service.id) != null) {
            emptyList()
        } else {
            listOf(
                ErrorMessage(
                    ErrorCodes.REJECTED,
                    "",
                    "service '${service.name.name}' has no superuser password",
                ),
            )
        }

    /**
     * What a link to an instance can carry over: where it listens, the superuser, and one group
     * per database with that database's owner - the role that was created with it and may do
     * anything inside it, which is what an application handed a database wants. The tenant ticks
     * groups, so an application that only needs one database is not handed the superuser with it.
     *
     * A per-database group is keyed by the database's name: stable while the database is
     * configured, and gone with it, so a link that still ticks it fails the apply rather than
     * starting the application without the credential it was configured with.
     */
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
            databases(configuration).map { database ->
                ServiceLinkVariableGroup(
                    id = databaseGroupId(database.name),
                    title = "Database '${database.name}'",
                    description = "The database and its owner, which may do anything inside it.",
                    segment = database.name,
                    variables =
                        listOf(
                            ServiceLinkVariable(DATABASE_VARIABLE, "The name of the database."),
                            ServiceLinkVariable(USER_VARIABLE, "The owner of the database."),
                            ServiceLinkVariable(PASSWORD_VARIABLE, "The password of the owner.", secret = true),
                        ),
                )
            }

    /**
     * The values behind [linkVariableGroups] for [deployment]. The host is the deployment's
     * machine, which exists by the time a linking service is applied; a deployment without one
     * has nothing to link to yet, and says so.
     */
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
        val password =
            password(service.id)
                ?: throw IllegalStateException("${service.logText()} has no superuser password")

        val databases =
            databases(configuration).associate { database ->
                val ownerPassword =
                    rolePassword(service.id, database.name)
                        ?: throw IllegalStateException("${service.logText()} has no password for database '${database.name}'")
                databaseGroupId(database.name) to
                    mapOf(
                        DATABASE_VARIABLE to database.name,
                        USER_VARIABLE to database.name,
                        PASSWORD_VARIABLE to ownerPassword,
                    )
            }

        return mapOf(
            CONNECTION_GROUP to mapOf(HOST_VARIABLE to host, PORT_VARIABLE to PORT.toString()),
            ADMIN_GROUP to mapOf(USER_VARIABLE to SUPERUSER, PASSWORD_VARIABLE to password),
        ) + databases
    }

    /**
     * The roles applied to the machine the instance runs on: the storage roots, the instance
     * itself, and the shipper that carries its journal to the environment's log store. The
     * machine is the server entity's own resource group and is only referenced here, through the
     * lookup its provider's factory hands out.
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
                // built once and handed to the shipper: the shipper reads the log the
                // instance writes, and the path is the instance's to state
                val postgres = postgresRole(deployment, version(deployment))

                listOf(
                    CommonRole(),
                    // the storage roots have to exist before anything writes below them, and the
                    // device the volume root is mounted from is assigned when the machine's volume
                    // is created - so it is only knowable once the machine has been resolved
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
                SUPERUSER,
                SecretLookup(SecretType.ServicePostgresqlPassword, deployment.service.id),
                PORT,
            )

        return ResourceGroup(groupName, listOf(roles) + contents(deployment, instance, roles))
    }

    /**
     * The databases and roles inside the instance. Every one of them depends on [roles]: there is
     * nothing to connect to until the role has installed the cluster, and the provisioners reach
     * it through an ssh tunnel to the same machine.
     *
     * A database's owner is created with it and named after it. The configured users are given a
     * grant on the database they name and own nothing, so what a user may do stays a property of
     * the grant rather than of who happens to have created a table.
     */
    private fun contents(
        deployment: DeploymentEntity,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ): List<BaseInfrastructureResource<*>> {
        val service = deployment.service
        val configuration = configuration(deployment)

        // Once per name: a role is cluster-wide, so a user two databases share is one role with
        // one password and a grant on each. Two resources of one name would both be applied, and
        // a grant could then depend on whichever of them the graph happened to hold.
        val allRoles = mutableMapOf<String, PostgresqlUser>()

        fun role(name: String) = allRoles.getOrPut(name) { postgresqlUser(service.id, name, instance, roles) }

        val grants = mutableListOf<PostgresqlDatabaseGrant>()
        val databases =
            databases(configuration).map { database ->
                val owner = role(database.name)
                val resource = PostgresqlDatabase(database.name, owner, instance, setOf(roles))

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
        service: ServiceId,
        name: String,
        instance: PostgresqlInstance,
        roles: AnsibleRoles,
    ) = PostgresqlUser(name, SecretLookup(ServicePostgresqlUserPassword(name), service), instance, setOf(roles))

    /**
     * The instance itself. Its data goes on the volume, which is the storage that survives the
     * machine - a database rebuilt from nothing on every replacement is not a database.
     *
     * The instance is named after the service's resource id: twelve characters of `[a-z0-9]`,
     * which is what the role accepts as a systemd instance name, and stable across deployments,
     * so a replacement machine comes up with the cluster the clients already know.
     */
    private fun postgresRole(
        deployment: DeploymentEntity,
        version: Int,
    ): PostgresStandaloneRole {
        val service = deployment.service
        val password =
            password(service.id)
                ?: throw IllegalStateException("${service.logText()} has no superuser password")

        return PostgresStandaloneRole(
            id = service.resourceId.id,
            baseDataDir = ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY),
            password = password,
            port = PORT,
            version = version,
        )
    }

    /**
     * Ships what the instance writes to the environment's log store, labelled with what runs on
     * the machine.
     *
     * Two sources, because a PostgreSQL instance writes in two places. The unit's journal holds
     * what systemd and the postmaster say around a start or a stop. The server's own log is a
     * file its logging collector owns - one json document per record - and that is where every
     * statement error, connection failure and checkpoint warning goes. Shipping only the journal
     * would leave the log view showing a start line and nothing else.
     *
     * The file is read from the path [PostgresStandaloneRole] states, never one assembled here,
     * and the shipper's user joins the group that may read it.
     *
     * The machine writes with a token minted for it alone, which the log store's proxy files under
     * the tenant and environment the token names - see [JavaSpringService], which ships the same
     * way for the same reasons.
     */
    private fun vectorServiceRole(
        deployment: DeploymentEntity,
        serverResourceId: ServerResourceId,
        postgres: PostgresStandaloneRole,
    ): VectorServiceRole {
        val service = deployment.service
        val tenant = LogsTenant(service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

        return VectorServiceRole(
            units = listOf(unitName(service.resourceId.id, postgres.version)),
            // jsonlog writes `<name>.json`, one file per weekday
            logFiles = listOf("${postgres.logDir}/*.json"),
            logFilesFormat = VectorFileFormat.postgres_json,
            logFilesGroup = LOG_GROUP,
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
            // postgres writes plain text to its journal, whatever the applications around it do
            structuredLogging = false,
        )
    }

    /**
     * The version the deployment pinned. A deployment rolls out the configuration version it was
     * created with, and since the version cannot change that is the same version the service was
     * created with - read from the pinned document all the same, so nothing here has to assume it.
     */
    private fun version(deployment: DeploymentEntity): Int = version(configuration(deployment))

    /** The configuration document the deployment pinned. */
    private fun configuration(deployment: DeploymentEntity): Map<String, Any> {
        val service = deployment.service
        val permissions = ResourcePermissions.tenantPermissions(service.resourceGroup.tenant.name)
        return serviceService.getConfiguration(service.id, permissions, deployment.version).orEmpty()
    }

    /** The stored version, falling back to the default a service without one would have been seeded with. */
    fun version(configuration: Map<String, Any?>): Int =
        frontendConfiguration.editor
            .valueOf(configuration, versionOption)
            ?.toIntOrNull()
            ?: DEFAULT_VERSION

    companion object {
        const val TYPE = "postgresql-standalone"

        /** Configuration attribute the major version is stored under. */
        const val VERSION = "version"

        /** Configuration attribute the databases are stored under, and the one they nest their users under. */
        const val DATABASES = "databases"
        const val USERS = "users"

        /** Attributes of an entry of one of those lists. */
        const val NAME = "name"
        const val ADMIN = "admin"
        const val READ = "read"
        const val WRITE = "write"

        /** The editor section holding both lists. */
        const val CONTENTS_SECTION = "contents"

        /**
         * Names the instance has already given to something of its own: the superuser, and the
         * three databases every cluster is created with.
         */
        val RESERVED_NAMES = setOf(SUPERUSER, "postgres", "template0", "template1")

        /** The create wizard's own step, the one thing that has to be decided up front. */
        const val INSTANCE_STEP = "instance"

        /** The major versions that can be chosen; all of them are in the PGDG apt repository. */
        val SUPPORTED_VERSIONS = listOf(16, 17, 18)

        /** What a create that named no version gets: the newest one that can be chosen. */
        val DEFAULT_VERSION = SUPPORTED_VERSIONS.max()

        /**
         * Where the instance listens. Fixed rather than configurable: an instance has its
         * machine to itself, so there is nothing to move out of the way of.
         */
        const val PORT = 5432

        /** The role's superuser, whose password [password] holds. */
        const val SUPERUSER = "rds"

        /** The link variable groups an instance offers, and the bare variable names inside them. */
        const val CONNECTION_GROUP = "connection"
        const val ADMIN_GROUP = "admin"
        const val ADMIN_SEGMENT = "ADMIN"
        const val HOST_VARIABLE = "HOST"
        const val PORT_VARIABLE = "PORT"
        const val USER_VARIABLE = "USER"
        const val PASSWORD_VARIABLE = "PASSWORD"
        const val DATABASE_VARIABLE = "DATABASE"

        /** The group of one database, keyed by its name. */
        fun databaseGroupId(database: String) = "database:$database"

        /**
         * The unix group the server's log belongs to - the one the postgresql package creates,
         * not the database superuser above. The shipper's user joins it to read the log.
         */
        const val LOG_GROUP = "postgres"

        /** The systemd unit the role installs for an instance, which is what the shipper reads. */
        fun unitName(
            instanceId: String,
            version: Int,
        ) = "postgresql@$version-$instanceId.service"
    }
}

/** One database of a [PostgresqlStandaloneService], with the users that may reach it. */
data class PostgresqlDatabaseConfiguration(
    val name: String,
    val users: List<PostgresqlDatabaseUserConfiguration>,
)

/** One login role of a [PostgresqlStandaloneService], and what it may do in its database. */
data class PostgresqlDatabaseUserConfiguration(
    val name: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
)

/**
 * What a database or a role may be called: the same shape every other name in blcks has, so a
 * database can be named after the thing that uses it. Postgres would take far more, quoted, and a
 * dash does need quoting at a psql prompt - `\c "orders-eu"` - but every identifier the
 * provisioner writes goes through `enquoteIdentifier`, so the quoting is not the caller's problem.
 */
private fun identifierValidator(kind: String) =
    RegexValidator(
        "[a-z][a-z0-9_-]{0,62}",
        "a $kind name starts with a lowercase letter and continues with lowercase letters, digits, underscores or dashes",
    )

/** The values this list holds more than once, each named once. */
private fun List<String>.duplicates() = groupingBy { it }.eachCount().filterValues { it > 1 }.keys
