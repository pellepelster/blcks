package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.EnvironmentEntityListConfigurationOption
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.validate
import de.solidblocks.cloud.controller.services.pages.model.DomainAssignmentConfig
import de.solidblocks.cloud.controller.services.pages.model.PageBucket
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig.Companion.DOMAINS
import de.solidblocks.cloud.controller.utils.afterCommitOrNow
import de.solidblocks.cloud.model.deployments.DeploymentEntity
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
import java.time.Instant

data class PageCredentials(
    val accessKey: String,
    val secretKey: String,
)

@Component
class PagesService(
    @Lazy private val caddyProxyManager: CaddyProxyManager,
    private val pageBucketResolver: PageBucketResolver,
    private val environmentService: EnvironmentService,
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
            description = "The domains serving this page, and the environment each is served in.",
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
    ): List<ErrorMessage> {
        val permissions = ResourcePermissions.tenantPermissions(tenant.name)
        val taken =
            environmentService.list(tenant.id, permissions).any { environment ->
                pageBucketResolver.claimants(bucket(tenant.name.name, environment.name.name, name)).isNotEmpty()
            }

        return if (taken) {
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "a page with this name already exists"))
        } else {
            emptyList()
        }
    }

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        if (!PagesServiceConfig.hasDomains(configuration)) return emptyList()
        val tenant = existing.resourceGroup.tenant
        val permissions = ResourcePermissions.tenantPermissions(tenant.name)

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
                                "the selected domain is not one of the domains of this account",
                            ),
                        )

                buildList {
                    if (!domain.isVerified) {
                        add(
                            ErrorMessage(
                                ErrorCodes.DOMAIN_NOT_VERIFIED,
                                domainsOption.attribute,
                                "'${domain.name.name}' is not verified yet and cannot serve a page",
                            ),
                        )
                    }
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
                                "the selected environment is not one of the environments of this account",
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

    override fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ) = listOf(SecretType.PagesAccessKey, SecretType.PagesSecretKey)

    override val supportsSecretRotation = true

    override fun beforeDeploy(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        secrets(serviceEnvironment, configuration)
            .filter { secretService.get(it, serviceEnvironment.id) == null }
            .forEach { secretService.create(it, serviceEnvironment.id, RandomSecrets.urlSafeToken()) }
    }

    private fun reconcileAfterCommit() = afterCommitOrNow("reconciling caddy") { caddyProxyManager.reconcile() }

    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        val messages = changeLog(service, configuration, permissions)
        reconcileAfterCommit()
        return messages
    }

    override fun afterDelete(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
        afterCommitOrNow("forgetting the page buckets") { pageBucketResolver.forget() }
        reconcileAfterCommit()
    }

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
                        if (id in current) {
                            ActivityLogMessage("${it.logText()} was moved to $where")
                        } else {
                            ActivityLogMessage("${it.logText()} was added in $where")
                        }
                    }
                }

        return removed + assigned
    }

    fun credentials(id: ServiceEnvironmentId): PageCredentials? {
        val accessKey = secretService.get(SecretType.PagesAccessKey, id) ?: return null
        val secretKey = secretService.get(SecretType.PagesSecretKey, id) ?: return null
        return PageCredentials(accessKey, secretKey)
    }

    fun credentials(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): PageCredentials? = serviceEnvironmentsRepository.get(service, environment, permissions)?.let { credentials(it.id) }

    private fun credentials(page: PageBucket): PageCredentials? = credentials(page.service.id, page.environment.id, adminPermissions())

    fun pageForBucket(bucket: String): PageBucket? = pageBucketResolver.resolve(bucket)

    fun resolveSecretKey(
        bucket: String,
        accessKeyId: String,
    ): String? {
        val page = pageForBucket(bucket) ?: return null
        val credentials = credentials(page) ?: return null
        return credentials.secretKey.takeIf { credentials.accessKey == accessKeyId }
    }

    override val requiresServer = false

    override val supportsTakeout = true

    override fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ) {
        val service = deployment.service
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

        fun bucket(
            tenantName: String,
            environmentName: String,
            pageName: String,
        ) = "$tenantName-$environmentName-$pageName"
    }
}
