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

    // Microsecond precision, like Postgres timestamptz, so a re-read entity compares equal.
    fun modelNow(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"

    const val DEFAULT_RESOURCE_GROUP_NAME = "default"

    // --- resource names ---
    //
    // `<type>Name` is read by a person and is made of tenant-chosen names. `<type>ResourceName`
    // names something outside blcks and is made of resource ids only, so it never changes.
    // Resource ids come from `ResourceIds.kt`; this file only joins them.
    //
    // A provider name starts with the tenant, because a bucket name is unique in all of AWS. A
    // name on a server starts with the environment, to stay short - see [serviceResourceName].

    /**
     * What an environment is named at a provider: `<tenant rid>-<env rid>`. One name for the
     * bucket, the IAM user and the network of the environment, so they cannot drift apart.
     */
    fun environmentResourceName(entity: EnvironmentEntity) = environmentResourceName(entity.toReference())

    /** The same name from a reference. */
    fun environmentResourceName(entity: EnvironmentEntityReference) = "${entity.tenant.resourceId}-${entity.resourceId}"

    /**
     * What a server is named at a provider: `<environment resource name>-<server rid>`. Used for
     * a hetzner server with its ssh key and volume, and for a libvirt domain.
     *
     * 38 characters and a valid dns label, because a provider makes it the host name. The
     * readable name the console shows is [serverName].
     */
    fun serverResourceName(server: EnvironmentServerEntity) = serverResourceName(server.environment, server.resourceId)

    /**
     * The same name from what a deployment carries. A deployment looks the server up by this
     * name to hang its roles off.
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
     * What a service is named on the server it is deployed to: `<env rid>-<svc rid>`.
     *
     * Qualified by the environment, because services on one server share a namespace: systemd
     * unit, linux user, directory under /opt, pgBackRest stanza. Two segments of 12 keep it
     * within the 32 characters a linux account name may have.
     */
    fun serviceResourceName(entity: DeploymentEntity) = "${entity.environment.resourceId}-${entity.service.resourceId}"

    /**
     * The same name for a PostgreSQL instance, joined by "_": systemd unescapes "-" to "/" in a
     * template unit instance name, so a dash names a path under /etc/postgresql that cannot exist.
     */
    fun postgresInstanceResourceName(entity: DeploymentEntity) = serviceResourceName(entity).replace('-', '_')

    /**
     * The name a service answers under, relative to the root domain and lower-cased:
     * `<service>.<environment>.<tenant>`. This is the record a provider publishes;
     * [serviceDomain] is the same name as a client dials it.
     *
     * Names, not resource ids, because a person reads it and a name never changes. Null when one
     * name is not a dns label (see `EntityNames.VALID_NAME`); the service is then deployed
     * without a domain.
     */
    fun serviceDomainName(entity: DeploymentEntity): String? =
        listOf(entity.service.name.name, entity.environment.name.name, entity.environment.tenant.name.name)
            .map { it.lowercase() }
            .takeIf { segments -> segments.all { it.matches(DNS_LABEL) } }
            ?.joinToString(".")

    /**
     * [serviceDomainName] under [rootDomain], fully qualified: what a certificate is issued for.
     * Null when the result is not a domain name.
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
     * What a server is called where a person reads it: the pair it belongs to and the slot it
     * fills. Stored on the server row, shown by the console and the API. A provider is told
     * [serverResourceName] instead, and gets these names as labels.
     */
    fun serverName(
        tenant: TenantName,
        environment: EnvironmentName,
        service: ServiceName,
        role: String = "default",
        index: Int = 0,
    ) = "${tenant.name}-${environment.name}-${service.name}-$role-$index"

    // A resource group is a blcks concept, never made at a provider, so it is in neither family.

    fun resourceGroupName(entity: DeploymentEntity) = "deployment-${entity.resourceId}"

    fun resourceGroupName(entity: EnvironmentEntity) = "environment-${entity.resourceId}"

    fun resourceGroupName(entity: BaseServerEntity) = "server-${entity.resourceId}"

    /**
     * The environment variable a link hands the linking service: `BLCKS`, the target's name, the
     * group's segment when it has one, then the variable, upper-cased and joined by `_`. Every
     * character a shell would not accept becomes `_`.
     */
    fun linkVariableName(
        target: ServiceName,
        segment: String?,
        variable: String,
    ) = listOfNotNull(LINK_VARIABLE_PREFIX, target.name, segment, variable).joinToString("_") { variableSegment(it) }

    /** What every link variable name starts with, before the target name; see [linkVariableName]. */
    const val LINK_VARIABLE_PREFIX = "BLCKS"

    private fun variableSegment(value: String) = value.uppercase().replace(Regex("[^A-Z0-9]"), "_")

    // --- storage paths ---
    //
    // The only place a storage path is assembled, so two halves cannot drift onto different data.
    // Directory names come from StorageConstants, which the blob store renders addresses with.
    // See doc/architecture/STORAGE.md.

    /**
     * Mount point of a storage type: `/storage/<type>`. Rendered in `StorageConstants`, which the
     * ansible role that prepares a root is handed.
     */
    fun storageRoot(type: StorageType) = StorageConstants.storageRoot(type)

    /** Live data on a server: `/storage/<type>/data`. */
    fun dataRoot(type: StorageType) = "${storageRoot(type)}/${StorageConstants.DATA_DIRECTORY}"

    /** Backup repositories on a server: `/storage/<type>/backup`. */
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
     * Data a [deployment] put on a server. A deployment names an environment and a service, so
     * both are in the path.
     */
    fun deploymentDataDir(
        type: StorageType,
        deployment: DeploymentEntity,
        dataType: String,
    ) = absolutePath(dataRoot(type), deploymentPath(deployment, dataType))

    /**
     * The pgBackRest repository of a [deployment] inside the environment's bucket:
     * `/tenants/<t>/environments/<e>/services/<s>/pgbackrest/<version>`. The tenant tree of
     * [deploymentBackupDir] without the server's root, because a bucket is a root of its own.
     *
     * [version] is the last segment blcks states: a cluster restores only into its own major
     * version. The role adds one segment below it, the digest of the repository passphrase,
     * because pgBackRest cannot read a repository written under another one.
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
     * The directory a page's uploaded files live in below [root] - the controller's own storage
     * root, or caddy's mount. Rendered from the segments the blob address uses, so the served
     * directory is the written one. Scoped to an environment, like [deploymentDataDir].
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
