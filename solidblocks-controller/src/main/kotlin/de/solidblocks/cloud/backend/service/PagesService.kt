package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.secret.SecretService
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64

/** Decrypted S3 credentials of a page service. */
data class PageCredentials(
    val accessKey: String,
    val secretKey: String,
)

@Component
class PagesService(
    // lazy: all three reach back into the service layer, which collects all managers
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val caddyProxyManager: CaddyProxyManager,
    @Lazy private val servicesService: ServicesService,
    private val environmentService: EnvironmentService,
    private val tenantsService: TenantsService,
    private val secretService: SecretService,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

    override val type = TYPE

    override fun frontendConfiguration() =
        ServiceFrontendConfiguration(
            type,
            // no extra steps: the registry's standard "General" step (required name)
            // is the whole create dialog
            ServiceFrontendConfigurationCreateWizard("Pages", emptyList()),
            ServiceFrontendConfigurationEditor(
                "Pages",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options = listOf(TextConfigurationOption("name", title = "Name", readonly = true)),
                    ),
                ),
            ),
        )

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        // runs inside the creating transaction: service row and credentials commit atomically
        secretService.create(SecretType.ServiceAccessKey, service.id, generateCredential())
        secretService.create(SecretType.ServiceSecretKey, service.id, generateCredential())
        deploy(service, permissions)
        caddyProxyManager.reconcile()
    }

    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        deploy(service, permissions)
        caddyProxyManager.reconcile()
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
                "not deploying page '${service.name.name}': tenant has no default environment"
            }
            return
        }

        deploymentService.create(service.id, environment.id, null, permissions)
    }

    /** The page's S3 credentials, or null when they do not exist (yet). */
    fun credentials(id: ServiceId): PageCredentials? {
        val accessKey = secretService.get(SecretType.ServiceAccessKey, id) ?: return null
        val secretKey = secretService.get(SecretType.ServiceSecretKey, id) ?: return null
        return PageCredentials(accessKey, secretKey)
    }

    /**
     * The page service a `<tenant name>-<page service name>` bucket belongs to. Both
     * sides may contain dashes, so every split point is tried until a pair matches.
     */
    fun pageForBucket(bucket: String): ServiceEntity? =
        bucket.indices
            .filter { bucket[it] == '-' }
            .firstNotNullOfOrNull { separator ->
                val tenantName = bucket.substring(0, separator)

                val tenant =
                    tenantsService.getByName(TenantName(tenantName), ResourcePermissions.adminPermissions())
                        ?: return@firstNotNullOfOrNull null

                servicesService
                    .listByType(tenant.id, TYPE, ResourcePermissions.tenantPermissions(tenant.name))
                    .firstOrNull { bucket(tenantName, it.name.name) == bucket }
            }

    /** Secret key for [accessKeyId] on [bucket], or null when bucket or key don't match. */
    fun resolveSecretKey(
        bucket: String,
        accessKeyId: String,
    ): String? {
        val page = pageForBucket(bucket) ?: return null
        val credentials = credentials(page.id) ?: return null
        return credentials.secretKey.takeIf { credentials.accessKey == accessKeyId }
    }

    companion object {
        const val TYPE = "pages"

        /** The S3 bucket a page service's files are uploaded to. */
        fun bucket(
            tenantName: String,
            pageName: String,
        ) = "$tenantName-$pageName"

        private fun generateCredential(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
