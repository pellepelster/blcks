package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.EntityListConfigurationOption
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.valueOf
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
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
import java.util.UUID

/** The page's S3 credentials, decrypted. */
data class PageCredentials(
    val accessKey: String,
    val secretKey: String,
)

@Component
class PagesService(
    // lazy: all three reach back into the service layer, which collects all managers
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val caddyProxyManager: CaddyProxyManager,
    @Lazy private val serviceService: ServiceService,
    private val environmentService: EnvironmentService,
    private val tenantService: TenantService,
    private val secretService: SecretService,
    private val domainService: DomainService,
    private val s3StorageBackend: S3StorageBackend,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

    override val type = TYPE

    private val domainsOption =
        EntityListConfigurationOption(
            attribute = DOMAINS,
            entity = "domains",
            title = "Domains",
            description = "Custom domains serving this page.",
        )

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            // no extra steps: the registry's standard "General" step (required name)
            // is the whole create dialog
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
     * The page's data goes into a bucket named after its tenant and itself, and that name
     * has to come back out again (see [pageForBucket]). A name whose bucket another page
     * already claims is therefore refused here rather than created into a bucket the two
     * would share: two pages of one tenant can reach this by living in different resource
     * groups, and two tenants by their names being one dash apart - only the second page
     * of such a pair gets this far, whichever way round it is created.
     *
     * [TenantService.validateAvailability] keeps new tenant names out of each other's
     * namespace, so from here on this is the second lock on the same door; it is what
     * covers the tenants that predate that rule.
     */
    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        if (pagesClaimingBucket(bucket(tenant.name.name, name)).isEmpty()) {
            emptyList()
        } else {
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "a page with this name already exists"))
        }

    /**
     * Every selected id must be a domain of the page's tenant that is not already
     * connected to another service.
     */
    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val ids = frontendConfiguration.editor.valueOf(configuration, domainsOption) ?: return emptyList()
        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)

        return ids.flatMap { raw ->
            val uuid =
                runCatching { UUID.fromString(raw) }.getOrNull()
                    ?: return@flatMap listOf(
                        ErrorMessage(ErrorCodes.INVALID_DOMAIN, domainsOption.attribute, "'$raw' is not a valid domain id"),
                    )
            val domain =
                domainService.get(DomainId(uuid), permissions)
                    ?: return@flatMap listOf(
                        ErrorMessage(
                            ErrorCodes.UNKNOWN_DOMAIN,
                            domainsOption.attribute,
                            "'$raw' is not one of the tenant's domains",
                        ),
                    )
            if (domain.service != null && domain.service != existing.id) {
                listOf(
                    ErrorMessage(
                        ErrorCodes.DOMAIN_IN_USE,
                        domainsOption.attribute,
                        "'${domain.name.name}' is already connected to another service",
                    ),
                )
            } else {
                emptyList()
            }
        }
    }

    /** Overlays the connected domains, whose truth lives on the domain side. */
    override fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> =
        configuration +
            (
                domainsOption.attribute to
                    domainService.listForService(service.id, permissions).map { it.id.uuid.toString() }
            )

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        // runs inside the creating transaction: service row and credentials commit atomically
        secretService.create(SecretType.ServiceAccessKey, service.id, RandomSecrets.urlSafeToken())
        secretService.create(SecretType.ServiceSecretKey, service.id, RandomSecrets.urlSafeToken())
        deploy(service, permissions)
        reconcileAfterCommit()
    }

    /**
     * A page's routes follow its service row and the domains pointed at it - not anything a
     * deployment provisions. A pages deployment has no resources, so its diff never finds changes
     * and no apply job runs, which is why this cannot hang off `afterDeploy`: the page would stay
     * unreachable until the next periodic reconcile.
     *
     * Pushed once the creating or updating transaction commits, so caddy is never handed a route
     * for a page whose row rolled back.
     */
    private fun reconcileAfterCommit() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            caddyProxyManager.reconcile()
            return
        }

        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                // must not throw: the row is committed, and failing here would report an
                // operation that succeeded as a failure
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
        deploy(service, permissions)
        reconcileAfterCommit()
        return messages
    }

    private fun changeLog(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        val ids = frontendConfiguration.editor.valueOf(configuration, domainsOption) ?: return emptyList()
        val selected =
            ids
                .mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
                .map { DomainId(it) }
                .toSet()
        // kept as entities: a disconnected domain still has to name itself in the log
        val current = domainService.listForService(service.id, permissions)

        val removed =
            current
                .filter { it.id !in selected }
                .mapNotNull { domain ->
                    domainService.assignService(domain.id, null, permissions)?.let {
                        ActivityLogMessage("${domain.logText()} was removed")
                    }
                }
        val added =
            (selected - current.map { it.id }.toSet()).mapNotNull { id ->
                domainService.assignService(id, service.id, permissions)?.let {
                    ActivityLogMessage("${it.logText()} was added")
                }
            }

        return removed + added
    }

    /**
     * Every created or updated page is rolled out right away: a deployment of the
     * latest configuration into the tenant's default environment. Skipped (with a
     * warning) when the tenant has no default environment yet.
     */
    private fun deploy(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
        val environment = environmentService.getDefault(service.resourceGroup.tenant.id, permissions)
        if (environment == null) {
            logger.warn {
                "not deploying ${service.logText()}: tenant has no default environment"
            }
            return
        }

        deploymentService.create(service.id, environment.id, null, permissions)
    }

    fun credentials(id: ServiceId): PageCredentials? {
        val accessKey = secretService.get(SecretType.ServiceAccessKey, id) ?: return null
        val secretKey = secretService.get(SecretType.ServiceSecretKey, id) ?: return null
        return PageCredentials(accessKey, secretKey)
    }

    /**
     * The page service a `<tenant name>-<page service name>` bucket belongs to.
     *
     * Both sides may contain dashes, so the split point is ambiguous: `acme-my-site`
     * reads as tenant `acme` with page `my-site` just as well as tenant `acme-my` with
     * page `site`, and both pairs can exist at once - tenant names are chosen at
     * registration. Taking the first match would therefore hand one tenant's bucket to
     * another tenant's page, so the name only maps to a page when exactly one candidate
     * claims it; a contested bucket resolves to nothing at all.
     */
    fun pageForBucket(bucket: String): ServiceEntity? {
        val claimants = pagesClaimingBucket(bucket)

        if (claimants.size > 1) {
            logger.warn {
                "bucket '$bucket' is claimed by ${claimants.size} pages " +
                    "(${claimants.joinToString { it.resourceId.id }}), refusing to resolve it"
            }
            return null
        }

        return claimants.singleOrNull()
    }

    /**
     * Every page whose `<tenant name>-<page name>` is [bucket]. More than one means the
     * name is contested and belongs to none of them; none means it is free to take.
     */
    private fun pagesClaimingBucket(bucket: String): List<ServiceEntity> =
        bucket.indices
            .filter { bucket[it] == '-' }
            .flatMap { separator -> pagesForBucket(bucket.substring(0, separator), bucket) }

    /** Empty when the tenant does not exist. */
    private fun pagesForBucket(
        tenantName: String,
        bucket: String,
    ): List<ServiceEntity> {
        // a split can cut the name anywhere, so the left side is not necessarily a
        // well-formed entity name
        val tenant =
            runCatching { TenantName(tenantName) }
                .getOrNull()
                ?.let { tenantService.getByName(it, ResourcePermissions.adminPermissions()) }
                ?: return emptyList()

        return serviceService
            .listByType(tenant.id, TYPE, ResourcePermissions.tenantPermissions(tenant.name))
            .filter { bucket(tenantName, it.name.name) == bucket }
    }

    fun resolveSecretKey(
        bucket: String,
        accessKeyId: String,
    ): String? {
        val page = pageForBucket(bucket) ?: return null
        val credentials = credentials(page.id) ?: return null
        return credentials.secretKey.takeIf { credentials.accessKey == accessKeyId }
    }

    override val supportsTakeout = true

    /**
     * Everything the page serves, as `data/<key>` entries beside a manifest naming what
     * the archive came from.
     *
     * Objects are listed and streamed one at a time - a page can hold more data than
     * fits in memory, and [S3StorageBackend] is paginated for the same reason. A page
     * that was never uploaded to has no bucket directory at all, which is an empty
     * takeout rather than a failure.
     */
    override fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ) {
        val service = deployment.service
        val bucket = bucket(service.resourceGroup.tenant.name.name, service.name.name)

        // The takeout reads the storage by bucket name, and that name is a lossy join of
        // two names (see pageForBucket) - a bucket another tenant's page also claims would
        // otherwise be walked into this archive and handed to whoever requested it. Export
        // only what the name resolves back to unambiguously; a contested bucket fails the
        // takeout rather than exporting the wrong page's data or, just as bad, silently
        // exporting nothing.
        val resolved = pageForBucket(bucket)
        check(resolved != null && resolved.id == service.id) {
            "page '${service.name.name}' (${service.resourceId.id}) does not unambiguously own its bucket '$bucket'"
        }

        var objects = 0L
        try {
            var startAfter: String? = null
            do {
                val listing = s3StorageBackend.listObjects(bucket, null, null, startAfter, LIST_PAGE_SIZE)
                listing.objects.forEach { info ->
                    // deleted between listing and reading: skip it rather than fail the takeout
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

        /** Configuration attribute the connected domains are posted and read under. */
        const val DOMAINS = "domains"

        /** Objects fetched per listing round; the walk is paginated, never held whole. */
        private const val LIST_PAGE_SIZE = 1000

        fun bucket(
            tenantName: String,
            pageName: String,
        ) = "$tenantName-$pageName"
    }
}
