package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.EntityListConfigurationOption
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig.Companion.DOMAINS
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

data class PageCredentials(
    val accessKey: String,
    val secretKey: String,
)

@Component
class PagesService(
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

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        if (!PagesServiceConfig.hasDomains(configuration)) return emptyList()
        val permissions = ResourcePermissions.tenantPermissions(existing.resourceGroup.tenant.name)

        val malformed =
            PagesServiceConfig.malformedDomainIds(configuration).map {
                ErrorMessage(ErrorCodes.INVALID_DOMAIN, domainsOption.attribute, "'$it' is not a valid domain id")
            }

        val connected =
            PagesServiceConfig.from(configuration).domains.flatMap { id ->
                val domain =
                    domainService.get(id, permissions)
                        ?: return@flatMap listOf(
                            ErrorMessage(
                                ErrorCodes.UNKNOWN_DOMAIN,
                                domainsOption.attribute,
                                "'${id.uuid}' is not one of the tenant's domains",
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

        return malformed + connected
    }

    override fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> =
        configuration + PagesServiceConfig(domainService.listForService(service.id, permissions).map { it.id }).toConfiguration()

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        secretService.create(SecretType.ServiceAccessKey, service.id, RandomSecrets.urlSafeToken())
        secretService.create(SecretType.ServiceSecretKey, service.id, RandomSecrets.urlSafeToken())
        deploy(service, permissions)
        reconcileAfterCommit()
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
        deploy(service, permissions)
        reconcileAfterCommit()
        return messages
    }

    private fun changeLog(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        if (!PagesServiceConfig.hasDomains(configuration)) return emptyList()
        val selected = PagesServiceConfig.from(configuration).domains.toSet()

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

    private fun pagesClaimingBucket(bucket: String): List<ServiceEntity> =
        bucket.indices
            .filter { bucket[it] == '-' }
            .flatMap { separator -> pagesForBucket(bucket.substring(0, separator), bucket) }

    private fun pagesForBucket(
        tenantName: String,
        bucket: String,
    ): List<ServiceEntity> {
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

    override fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ) {
        val service = deployment.service
        val bucket = bucket(service.resourceGroup.tenant.name.name, service.name.name)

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

        private const val LIST_PAGE_SIZE = 1000

        fun bucket(
            tenantName: String,
            pageName: String,
        ) = "$tenantName-$pageName"
    }
}
