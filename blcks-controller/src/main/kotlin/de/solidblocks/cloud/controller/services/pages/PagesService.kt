package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.EnvironmentEntityListConfigurationOption
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.validate
import de.solidblocks.cloud.controller.services.pages.model.DomainAssignmentConfig
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig.Companion.DOMAINS
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.secret.SecretService
import de.solidblocks.s3.storage.BinaryStorageS3Backend
import de.solidblocks.s3.storage.NoSuchBucketException
import de.solidblocks.s3.storage.S3StorageBackend
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant

data class PageCredentials(
    val accessKey: String,
    val secretKey: String,
)

@Component
class PagesService(
    @Lazy private val caddyProxyManager: CaddyProxyManager,
    @Lazy private val serviceService: ServiceService,
    private val environmentService: EnvironmentService,
    private val tenantService: TenantService,
    private val secretService: SecretService,
    private val domainService: DomainService,
    private val s3StorageBackend: S3StorageBackend,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

    override val type = TYPE

    private val domainsOption =
        EnvironmentEntityListConfigurationOption(
            attribute = DOMAINS,
            entity = "domains",
            title = "Domains",
            description = "Custom domains serving this page, and the environment each is served in.",
        )

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "Pages",
                emptyList(),
                description = "Static websites, served on your own domains",
            ),
            ServiceFrontendConfigurationEditor(
                "Pages",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options =
                            listOf(
                                TextConfigurationOption("name", title = "Name", readonly = true),
                                domainsOption,
                            ),
                    ),
                ),
            ),
        )

    /**
     * A page publishes to one bucket per environment, and a bucket name has to lead back to one
     * page, so every bucket the new page would claim has to be free. Checking the claim rather than
     * the name also catches another tenant's page that renders the same bucket (see [pageForBucket]).
     */
    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val permissions = ResourcePermissions.tenantPermissions(tenant.name)
        val taken =
            environmentService.list(tenant.id, permissions).any { environment ->
                pagesClaimingBucket(bucket(tenant.name.name, environment.name.name, name)).isNotEmpty()
            }

        return if (taken) {
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "a page with this name already exists"))
        } else {
            emptyList()
        }
    }

    /**
     * The environment need not have a deployment: a domain is assigned before the first one, and
     * answers with the maintenance page until then.
     *
     * A domain below the root domain is refused here as well as on its create: a row that
     * predates that refusal must not reach the proxy through an assignment.
     */
    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        if (!PagesServiceConfig.hasDomains(configuration)) return emptyList()
        val tenant = existing.resourceGroup.tenant
        val permissions = ResourcePermissions.tenantPermissions(tenant.name)

        // the option's own structural checks first - ids that are ids, no domain listed twice -
        // so the lookups below only ever see entries worth looking up
        val structural = frontendConfiguration.editor.validate(configuration, domainsOption)
        if (structural.isNotEmpty()) return structural

        val environments = environmentService.list(tenant.id, permissions).map { it.id }.toSet()

        val assigned =
            PagesServiceConfig.from(configuration).domains.flatMap { assignment ->
                val domain =
                    domainService.get(assignment.domain, permissions)
                        ?: return@flatMap listOf(
                            ErrorMessage(
                                ErrorCodes.UNKNOWN_DOMAIN,
                                domainsOption.attribute,
                                "'${assignment.domain.uuid}' is not one of the tenant's domains",
                            ),
                        )

                buildList {
                    if (baseConfiguration.isPlatformDomain(domain.name.name)) {
                        add(
                            ErrorMessage(
                                ErrorCodes.NAME_RESERVED,
                                domainsOption.attribute,
                                "'${domain.name.name}' is below the platform's root domain and cannot serve a page",
                            ),
                        )
                    }
                    val service = domain.assignment?.service
                    if (service != null && service.id != existing.id) {
                        add(
                            ErrorMessage(
                                ErrorCodes.DOMAIN_IN_USE,
                                domainsOption.attribute,
                                "'${domain.name.name}' is already connected to another service",
                            ),
                        )
                    }
                    if (assignment.environment !in environments) {
                        add(
                            ErrorMessage(
                                ErrorCodes.UNKNOWN_ENVIRONMENT,
                                domainsOption.attribute,
                                "'${assignment.environment.uuid}' is not one of the tenant's environments",
                            ),
                        )
                    }
                }
            }

        return assigned
    }

    override fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> = configuration + PagesServiceConfig(assignments(service, permissions)).toConfiguration()

    /** What the page's domains say about themselves, which is where the assignment is kept. */
    private fun assignments(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) = domainService.listForService(service.id, permissions).mapNotNull { domain ->
        domain.assignment?.let { DomainAssignmentConfig(domain.id, it.environment.id) }
    }

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        reconcileAfterCommit()
    }

    /**
     * The key pair that publishes to this environment's bucket. One environment's content is not
     * the other's, so a key handed out for staging cannot publish over what production serves.
     */
    override fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ) = listOf(SecretType.PagesAccessKey, SecretType.PagesSecretKey)

    /**
     * Rotating takes the retired key out of use at once, because the publish endpoint reads the
     * active generation (see [credentials]). A leaked key stops working without a deployment.
     */
    override val supportsSecretRotation = true

    /**
     * Mints the key pair once per environment the page is deployed into. Each half on its own, so a
     * pair holding one of them keeps it rather than failing on the active-generation index.
     */
    override fun beforeDeploy(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        secrets(serviceEnvironment, configuration)
            .filter { secretService.get(it, serviceEnvironment.id) == null }
            .forEach { secretService.create(it, serviceEnvironment.id, RandomSecrets.urlSafeToken()) }
    }

    private fun reconcileAfterCommit() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            caddyProxyManager.reconcile()
            return
        }

        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() {
                    runCatching { caddyProxyManager.reconcile() }
                        .onFailure { logger.error(it) { "reconciling caddy after commit failed" } }
                }
            },
        )
    }

    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        val messages = changeLog(service, configuration, permissions)
        reconcileAfterCommit()
        return messages
    }

    /** The page's domains were unassigned with it; the proxy stops answering for them. */
    override fun afterDelete(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) = reconcileAfterCommit()

    private fun changeLog(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        if (!PagesServiceConfig.hasDomains(configuration)) return emptyList()

        val selected = PagesServiceConfig.from(configuration).domains.associate { it.domain to it.environment }
        val current = assignments(service, permissions).associate { it.domain to it.environment }

        val removed =
            (current.keys - selected.keys).mapNotNull { id ->
                domainService.unassign(id, permissions)?.let {
                    ActivityLogMessage("${it.logText()} was removed")
                }
            }

        val assigned =
            selected
                .filter { (id, environment) -> current[id] != environment }
                .mapNotNull { (id, environment) ->
                    domainService.assign(id, service.id, environment, permissions)?.let {
                        val where = it.assignment?.environment?.logText()
                        // "moved to" only when it was already served somewhere else, so the log
                        // reads as what happened rather than as a repeated addition
                        if (id in current) {
                            ActivityLogMessage("${it.logText()} was moved to $where")
                        } else {
                            ActivityLogMessage("${it.logText()} was added in $where")
                        }
                    }
                }

        return removed + assigned
    }

    /**
     * The keys that publish to one environment's bucket. Null while the page was never deployed
     * there, which is also when there is no bucket.
     *
     * The active generation, not the one a deployment pinned: a page is published through the
     * controller's own S3 endpoint, not onto a server, so no deployed copy of the key exists. A
     * rotation therefore takes the retired key out of use at once.
     */
    fun credentials(id: ServiceEnvironmentId): PageCredentials? {
        val accessKey = secretService.get(SecretType.PagesAccessKey, id) ?: return null
        val secretKey = secretService.get(SecretType.PagesSecretKey, id) ?: return null
        return PageCredentials(accessKey, secretKey)
    }

    /** The same, for a page addressed by the service and environment its bucket belongs to. */
    fun credentials(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): PageCredentials? = serviceEnvironmentsRepository.get(service, environment, permissions)?.let { credentials(it.id) }

    private fun credentials(page: PageBucket): PageCredentials? = credentials(page.service.id, page.environment.id, adminPermissions())

    /**
     * What a bucket name stands for: the page, and the environment whose content it holds.
     */
    data class PageBucket(
        val service: ServiceEntity,
        val environment: EnvironmentEntity,
    )

    fun pageForBucket(bucket: String): PageBucket? {
        val claimants = pagesClaimingBucket(bucket)

        if (claimants.size > 1) {
            logger.warn {
                "bucket '$bucket' is claimed by ${claimants.size} pages " +
                    "(${claimants.joinToString { it.service.resourceId.id }}), refusing to resolve it"
            }
            return null
        }

        return claimants.singleOrNull()
    }

    /**
     * A bucket is `<tenant>-<environment>-<page>` and all three names may hold a dash, so the split
     * cannot be read off the string. Every dash is tried as the end of the tenant name, and what
     * follows is matched against that tenant's environments and pages rather than split again.
     */
    private fun pagesClaimingBucket(bucket: String): List<PageBucket> =
        bucket.indices
            .filter { bucket[it] == '-' }
            .flatMap { separator ->
                pagesForBucket(bucket.substring(0, separator), bucket.substring(separator + 1))
            }

    private fun pagesForBucket(
        tenantName: String,
        rest: String,
    ): List<PageBucket> {
        val tenant =
            runCatching { TenantName(tenantName) }
                .getOrNull()
                ?.let { tenantService.getByName(it, ResourcePermissions.adminPermissions()) }
                ?: return emptyList()

        val permissions = ResourcePermissions.tenantPermissions(tenant.name)
        val pages = serviceService.listByType(tenant.id, TYPE, permissions)

        return environmentService.list(tenant.id, permissions).flatMap { environment ->
            val prefix = "${environment.name.name}-"
            if (!rest.startsWith(prefix)) {
                return@flatMap emptyList()
            }
            val pageName = rest.removePrefix(prefix)
            pages.filter { it.name.name == pageName }.map { PageBucket(it, environment) }
        }
    }

    fun resolveSecretKey(
        bucket: String,
        accessKeyId: String,
    ): String? {
        val page = pageForBucket(bucket) ?: return null
        val credentials = credentials(page) ?: return null
        return credentials.secretKey.takeIf { credentials.accessKey == accessKeyId }
    }

    /**
     * A page owns no server: its content is published to the environment's bucket and served from
     * there by the ingress, so a deployment provisions nothing of its own.
     */
    override val requiresServer = false

    override val supportsTakeout = true

    override fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ) {
        val service = deployment.service
        // a takeout is of a deployment, so it takes out the content of that deployment's
        // environment and not whatever the page holds elsewhere
        val environment = deployment.environment
        val bucket = bucket(service.resourceGroup.tenant.name.name, environment.name.name, service.name.name)

        val resolved = pageForBucket(bucket)
        check(resolved != null && resolved.service.id == service.id) {
            "page '${service.name.name}' (${service.resourceId.id}) does not unambiguously own its bucket '$bucket'"
        }

        var objects = 0L
        try {
            var startAfter: String? = null
            do {
                val listing = s3StorageBackend.listObjects(bucket, null, null, startAfter, LIST_PAGE_SIZE)
                listing.objects.forEach { info ->

                    val stored = s3StorageBackend.getObject(bucket, info.key) ?: return@forEach
                    zip.entry("data/${info.key}", info.lastModified) { stored.open() }
                    objects++
                }
                startAfter = listing.nextContinuationToken?.let { BinaryStorageS3Backend.decodeToken(it) }
            } while (listing.isTruncated && startAfter != null)
        } catch (e: NoSuchBucketException) {
            logger.info { "${service.logText()} has no stored data yet, taking out an empty archive" }
        }

        zip.json(
            "takeout.json",
            mapOf(
                "tenant" to service.resourceGroup.tenant.name.name,
                "environment" to environment.name.name,
                "page" to service.name.name,
                "serviceResourceId" to service.resourceId.id,
                "deploymentResourceId" to deployment.resourceId.id,
                "bucket" to bucket,
                "objects" to objects,
                "created" to Instant.now().toString(),
            ),
        )
    }

    companion object {
        const val TYPE = "pages"

        private const val LIST_PAGE_SIZE = 1000

        /**
         * The bucket a page publishes to. It names the environment as well as the page, so a client
         * publishing to one cannot reach another's content by leaving a name out.
         */
        fun bucket(
            tenantName: String,
            environmentName: String,
            pageName: String,
        ) = "$tenantName-$environmentName-$pageName"
    }
}
