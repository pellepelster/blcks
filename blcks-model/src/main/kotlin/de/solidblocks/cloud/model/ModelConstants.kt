package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    // Truncated to microseconds - Postgres timestamptz precision - so in-memory
    // entities compare equal to their re-read counterparts.
    fun modelNow(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"

    const val DEFAULT_RESOURCE_GROUP_NAME = "default"

    // --- resource names --------------------------------------------------------------------
    //
    // Two families of name live in this file, and the suffix says which one a function belongs
    // to. A `<type>Name` is read by a person: the console, the API and a log line show it, and it
    // is made of the names a tenant chose. A `<type>ResourceName` is what something outside blcks
    // is named - a bucket at AWS, a server at hetzner, a linux account on a machine - and it is
    // made of resource ids only, so it never carries a name and never has to change.
    //
    // A resource id is a different thing again, and it is not made here: `ResourceIds.kt` gives
    // each entity one, and this file only joins them.
    //
    // The two families use different prefixes on purpose. A name at a provider starts with the
    // tenant, because a bucket name is unique in all of AWS rather than in one account. A name on
    // a machine starts with the environment, because it must stay short - see
    // [serviceResourceName].

    /**
     * What an environment is named at a provider: `<tenant rid>-<env rid>`.
     *
     * One name for the whole environment, not one per resource type. The bucket of an environment,
     * the IAM user that writes to it and the network its servers share are all the environment's
     * own resource, and there is one of each, so they carry one name and cannot drift apart.
     */
    fun environmentResourceName(entity: EnvironmentEntity) = environmentResourceName(entity.toReference())

    /** The same name from a reference, which is all a deployment carries of its environment. */
    fun environmentResourceName(entity: EnvironmentEntityReference) = "${entity.tenant.resourceId}-${entity.resourceId}"

    /**
     * What a machine is named at a provider: `<environment resource name>-<server rid>`, for a
     * hetzner server and the ssh key and volume beside it, and for a libvirt domain.
     *
     * The machine also carries a readable name ([serverName]), which is what the console shows.
     * That name holds the service and the slot, and it is not what a provider is told - a provider
     * gets resource ids only.
     *
     * 38 characters and a valid dns label, because a provider makes this the host name of the
     * machine.
     */
    fun serverResourceName(server: EnvironmentServerEntity) = serverResourceName(server.environment, server.resourceId)

    /**
     * The same name from what a deployment carries: its environment and a reference to the machine
     * it landed on. A deployment looks the machine up by this name to hang its roles off.
     */
    fun serverResourceName(
        environment: EnvironmentEntityReference,
        server: ServerEntityReference,
    ) = serverResourceName(environment, server.resourceId)

    private fun serverResourceName(
        environment: EnvironmentEntityReference,
        server: ServerResourceId,
    ) = "${environmentResourceName(environment)}-$server"

    /**
     * What a service is named on the machine it is deployed to: `<env rid>-<svc rid>`.
     *
     * What a role installs on a machine shares one namespace with everything else on it: a
     * systemd unit, a linux user, a directory under /opt, a pgBackRest stanza. A bare service
     * resource id leaves two services that land on the same machine free to claim the same names;
     * qualifying it keeps them apart.
     *
     * Two segments of 12, so the name stays within the 32 characters a linux account name may
     * have - the java_service role names the account it runs as after this. That is why this one
     * starts with the environment and not, like [environmentResourceName], with the tenant.
     */
    fun serviceResourceName(entity: DeploymentEntity) = "${entity.environment.resourceId}-${entity.service.resourceId}"

    /**
     * The same name for a PostgreSQL instance, joined by "_" instead of "-".
     *
     * systemd unescapes "-" to "/" in a template unit's instance name, so a dash in the id of
     * `postgresql@<version>-<instance>.service` names a path under /etc/postgresql that can never
     * exist, and the instance never starts. The role asserts this as well.
     */
    fun postgresInstanceResourceName(entity: DeploymentEntity) = serviceResourceName(entity).replace('-', '_')

    /**
     * The name a service answers under in the environment it is deployed into, relative to the
     * root domain: `<service>.<environment>.<tenant>`.
     *
     * This is the record a provider publishes, so it is written without the root domain - a dns
     * record is named relative to the zone that holds it. [serviceDomain] is the same name as a
     * client dials it.
     *
     * Names, not resource ids: this is what a person reads and types. A name is unique in its
     * parent and does not change after the entity exists, so the domain of a service never moves.
     * The names are lower-cased, which is the same name - dns does not tell case apart.
     *
     * Null when one of the three names is not a dns label. A name may hold more than a label may
     * (see `EntityNames.VALID_NAME`), and a service whose name cannot be a domain is deployed
     * without one rather than not deployed at all.
     */
    fun serviceDomainName(entity: DeploymentEntity): String? =
        listOf(entity.service.name.name, entity.environment.name.name, entity.environment.tenant.name.name)
            .map { it.lowercase() }
            .takeIf { segments -> segments.all { it.matches(DNS_LABEL) } }
            ?.joinToString(".")

    /**
     * [serviceDomainName] under [rootDomain], fully qualified: what a certificate is issued for,
     * and what a client dials. Null when the result is not a domain name, [rootDomain] included.
     */
    fun serviceDomain(
        entity: DeploymentEntity,
        rootDomain: String,
    ): String? =
        serviceDomainName(entity)
            ?.let { "$it.${rootDomain.lowercase()}" }
            ?.takeIf { domain -> domain.split(".").let { it.size > 1 && it.all { label -> label.matches(DNS_LABEL) } } }

    /** One label of a domain name, as dns allows it: letters, digits and inner hyphens. */
    private val DNS_LABEL = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")

    /**
     * What a machine is called where a person reads it: the pair it belongs to and the slot it
     * fills. Stored on the server row, shown by the console and the API.
     *
     * Not what a provider is told. [serverResourceName] is the name the machine carries there, and
     * the names of this one travel to the provider as labels instead.
     */
    fun serverName(
        tenant: TenantName,
        environment: EnvironmentName,
        service: ServiceName,
        role: String = "default",
        index: Int = 0,
    ) = "${tenant.name}-${environment.name}-${service.name}-$role-$index"

    // A provisioner resource group is a blcks concept and is never made at a provider, so its name
    // belongs to neither family above: it names nothing outside blcks, and nothing chose it.

    fun resourceGroupName(entity: DeploymentEntity) = "deployment-${entity.resourceId}"

    fun resourceGroupName(entity: EnvironmentEntity) = "environment-${entity.resourceId}"

    fun resourceGroupName(entity: BaseServerEntity) = "server-${entity.resourceId}"

    /**
     * The environment variable a link hands the linking service: `BLCKS`, the target's name,
     * the group's segment when it has one, then the variable, all upper-cased and joined by `_`.
     * A service name is immutable, so a variable named after it never moves; every character a
     * shell would not accept in a name becomes `_`.
     */
    fun linkVariableName(
        target: ServiceName,
        segment: String?,
        variable: String,
    ) = listOfNotNull(LINK_VARIABLE_PREFIX, target.name, segment, variable).joinToString("_") { variableSegment(it) }

    private const val LINK_VARIABLE_PREFIX = "BLCKS"

    private fun variableSegment(value: String) = value.uppercase().replace(Regex("[^A-Z0-9]"), "_")

    // --- storage paths ---------------------------------------------------------------------
    //
    // The only place a storage path is assembled. Every consumer - an ansible role variable,
    // the root caddy is told to serve - takes a finished path from here, so a path cannot be
    // half-built in one place and finished in another, and the two halves cannot drift onto
    // different data. The directory names come from StorageConstants, which the blob store
    // renders its addresses with too. See doc/architecture/STORAGE.md.

    /**
     * Mount point of a storage type: `/storage/<type>`. Rendered in `StorageConstants`, because
     * the ansible role that prepares a root is handed it and cannot reach here.
     */
    fun storageRoot(type: StorageType) = StorageConstants.storageRoot(type)

    /** Live data on a machine: `/storage/<type>/data`. */
    fun dataRoot(type: StorageType) = "${storageRoot(type)}/${StorageConstants.DATA_DIRECTORY}"

    /** Backup repositories on a machine: `/storage/<type>/backup`. */
    fun backupRoot(type: StorageType) = "${storageRoot(type)}/${StorageConstants.BACKUP_DIRECTORY}"

    /**
     * Data owned by the platform itself rather than by a tenant, filed by what wrote it:
     * `/storage/<type>/data/<data type>`.
     */
    fun platformDataDir(
        type: StorageType,
        dataType: String,
    ): String {
        StorageConstants.requireValidSegment(dataType)
        return "${dataRoot(type)}/$dataType"
    }

    /**
     * Data a [deployment] put on a machine. A deployment names both an environment and a
     * service, so both are in the path; a service is never scoped to an environment on its
     * own, and outside a deployment there is no environment to take.
     */
    fun deploymentDataDir(
        type: StorageType,
        deployment: DeploymentEntity,
        dataType: String,
    ) = absolutePath(dataRoot(type), deploymentPath(deployment, dataType))

    /**
     * The pgBackRest repository of a [deployment], as a path inside the object storage bucket of
     * the environment it runs in.
     *
     * The same tenant tree a machine's storage follows ([deploymentBackupDir]), minus the machine's
     * root: a bucket is a root of its own. So the repository of one instance is
     * `/tenants/<t>/environments/<e>/services/<s>/pgbackrest/<version>`, and two services sharing
     * an environment's bucket can never write into one repository.
     *
     * [version] is the last segment blcks states, because a cluster restores only into its own
     * major version - the machine's data directory is separated the same way, and a repository
     * written by one major version must not be found by another.
     *
     * The role descends one segment below this on its own: the digest of the passphrase the
     * repository is encrypted with. It is the role's invariant and not a part of the layout -
     * pgBackRest neither reads nor re-encrypts a repository written under another passphrase, so
     * a rotated backup encryption key has to start a repository of its own.
     */
    fun pgbackrestRepositoryPath(
        deployment: DeploymentEntity,
        version: Int,
    ) = "/" + deploymentPath(deployment, StorageConstants.PGBACKREST_DIRECTORY, "$version").joinToString("/")

    /** The repository holding backups of [deploymentDataDir]'s data, below the backup root. */
    fun deploymentBackupDir(
        type: StorageType,
        deployment: DeploymentEntity,
        dataType: String,
    ) = absolutePath(backupRoot(type), deploymentPath(deployment, dataType))

    private fun deploymentPath(
        deployment: DeploymentEntity,
        dataType: String,
        vararg below: String,
    ): List<String> {
        StorageConstants.requireValidSegment(dataType)
        below.forEach { StorageConstants.requireValidSegment(it) }
        return StorageConstants.tenantPath(
            deployment.environment.tenant.resourceId,
            listOf(deployment.environment.resourceId, deployment.service.resourceId),
            listOf(dataType) + below,
        )
    }

    /**
     * The directory a page's uploaded files live in below [root], which is the storage root as
     * whoever reads them sees it - the controller's own for the storage that writes them, and
     * caddy's mount for the web server that serves them. Rendered from the same segments the
     * blob address is, so the served directory is the written one by construction.
     *
     * Scoped to an environment, like [deploymentDataDir]: a page runs in more than one, each
     * with its own content, and the domains assigned to an environment serve that content.
     */
    fun pageDataDir(
        root: String,
        tenantResourceId: TenantResourceId,
        environmentResourceId: EnvironmentResourceId,
        serviceResourceId: ServiceResourceId,
    ) = absolutePath(
        root,
        StorageConstants.tenantPath(
            tenantResourceId,
            listOf(environmentResourceId, serviceResourceId),
            listOf(StorageConstants.SERVICE_S3_DIRECTORY, StorageConstants.S3_DATA_DIRECTORY),
        ),
    )

    private fun absolutePath(
        root: String,
        segments: List<String>,
    ) = (listOf(root.trimEnd('/')) + segments).joinToString("/")
}
