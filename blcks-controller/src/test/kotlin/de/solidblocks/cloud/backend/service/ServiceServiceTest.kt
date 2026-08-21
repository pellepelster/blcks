package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.JobKey
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        ValidatingServiceManager::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class ServiceServiceTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val deploymentService: DeploymentService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val validatingServiceManager: ValidatingServiceManager,
        private val activityLogService: ActivityLogService,
        private val scheduler: Scheduler,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun pagesService(
            tenant: TenantEntity,
            name: String,
        ) = serviceService.create(tenant.id, "pages", name, emptyMap(), permissions(tenant))

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = pagesService(tenant, "my-service")

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe "pages"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `create creates a service of the given type in the default resource group`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx")

            val service =
                serviceService.create(tenant.id, "validating", "svc", configuration, permissions(tenant))

            service.name shouldBe ServiceName("svc")
            service.type shouldBe "validating"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `create rejects an invalid configuration without persisting`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                serviceService.create(
                    tenant.id,
                    "validating",
                    "rejected",
                    mapOf("reject" to true),
                    permissions(tenant),
                )
            }

            serviceService.list(tenant.id, permissions(tenant)) shouldHaveSize 0
        }

        @Test
        fun `create rejects an unknown service type`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                serviceService.create(tenant.id, "unknown", "svc", emptyMap(), permissions(tenant))
            }
        }

        @Test
        fun `update rejects an invalid configuration`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "svc", emptyMap(), permissions(tenant))

            shouldThrow<ValidationErrorsException> {
                serviceService.update(service.id, mapOf("reject" to true), permissions(tenant))
            }
        }

        @Test
        fun `delete soft-deletes a service and removes it from the list`() {
            val tenant = provisionTenant()
            val a = serviceService.create(tenant.id, "validating", "svc-a", emptyMap(), permissions(tenant))

            serviceService.delete(a.id, permissions(tenant)) shouldBe true

            serviceService.get(a.id, permissions(tenant)).shouldBeNull()
            serviceService.list(tenant.id, permissions(tenant)).map { it.id } shouldBe emptyList()
        }

        @Test
        fun `create schedules the recurring service health check job`() {
            val tenant = provisionTenant()

            val service = pagesService(tenant, "health-checked")

            scheduler.checkExists(JobKey.jobKey("ServiceHealthCheckJob", service.id.toString())) shouldBe true
        }

        @Test
        fun `delete removes the service's scheduled jobs`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "svc-jobs", emptyMap(), permissions(tenant))

            serviceService.delete(service.id, permissions(tenant)) shouldBe true

            scheduler.checkExists(JobKey.jobKey("ServiceHealthCheckJob", service.id.toString())) shouldBe false
        }

        @Test
        fun `delete throws an unbound error when the service still has an active deployment`(modelTestbed: ModelTestbed) {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "svc-a")
            val environment =
                modelTestbed.environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            modelTestbed.deploymentsRepository.create(service.id, environment.id, adminPermissions(), version = 0)

            val exception =
                shouldThrow<ValidationErrorsException> { serviceService.delete(service.id, permissions(tenant)) }
            exception.errors.single().code shouldBe "SERVICE_DEPLOYED"
            exception.errors.single().field shouldBe ""

            serviceService.get(service.id, permissions(tenant)).shouldNotBeNull()
        }

        @Test
        fun `delete returns false for an unknown service`() {
            val tenant = provisionTenant()

            serviceService.delete(ServiceId(UUID.randomUUID()), permissions(tenant)) shouldBe false
        }

        @Test
        fun `validateWizardStep rejects invalid step attributes`() {
            shouldThrow<ValidationErrorsException> {
                serviceService.validateWizardStep("validating", "step", mapOf("reject" to true))
            }
        }

        @Test
        fun `validateWizardStep passes for valid step attributes`() {
            serviceService.validateWizardStep("validating", "step", mapOf("image" to "nginx"))
        }

        @Test
        fun `validateWizardStep rejects an unknown service type`() {
            shouldThrow<ValidationErrorsException> {
                serviceService.validateWizardStep("unknown", "step", emptyMap())
            }
        }

        @Test
        fun `list returns the tenant's services`() {
            val tenant = provisionTenant()
            pagesService(tenant, "service-a")
            pagesService(tenant, "service-b")

            serviceService.list(tenant.id, permissions(tenant)) shouldHaveSize 2
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = pagesService(tenant, "my-service")

            serviceService.get(created.id, permissions(tenant))?.id shouldBe created.id
            serviceService.get(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `getConfiguration returns the configuration stored by the wizard`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx", "port" to "8080")
            val service =
                serviceService.create(tenant.id, "validating", "svc", configuration, permissions(tenant))

            serviceService.getConfiguration(service.id, permissions(tenant)) shouldBe configuration
            serviceService.getConfiguration(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update persists the given configuration`() {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "my-service")
            val configuration = mapOf<String, Any>("port" to "5432")

            val updated = serviceService.update(service.id, configuration, permissions(tenant))!!

            // the pages manager overlays its (empty) domain connections on every read
            serviceService.getConfiguration(updated.id, permissions(tenant)) shouldBe
                configuration + ("domains" to emptyList<String>())
        }

        @Test
        fun `update keeps the service name`() {
            val tenant = provisionTenant()
            val created = pagesService(tenant, "my-service")

            val updated = serviceService.update(created.id, emptyMap(), permissions(tenant))

            updated?.id shouldBe created.id
            updated?.name shouldBe ServiceName("my-service")
            serviceService.get(created.id, permissions(tenant))?.name shouldBe ServiceName("my-service")
        }

        @Test
        fun `update returns null for an unknown service`() {
            val tenant = provisionTenant()

            serviceService.update(ServiceId(UUID.randomUUID()), emptyMap(), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update does not affect another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = pagesService(tenantA, "service-a")

            serviceService.update(service.id, mapOf("image" to "hijacked"), permissions(tenantB)).shouldBeNull()
            serviceService.get(service.id, permissions(tenantA))?.name shouldBe ServiceName("service-a")
        }

        @Test
        fun `create invokes the manager's afterCreate hook`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx")

            val service =
                serviceService.create(tenant.id, "validating", "hooked", configuration, permissions(tenant))

            val call = validatingServiceManager.afterCreateCalls.single { it.first.id == service.id }
            call.first.name shouldBe ServiceName("hooked")
            call.second shouldBe configuration
        }

        @Test
        fun `update invokes the manager's afterUpdate hook`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "hooked", emptyMap(), permissions(tenant))
            val configuration = mapOf<String, Any>("image" to "nginx")

            serviceService.update(service.id, configuration, permissions(tenant))

            val call = validatingServiceManager.afterUpdateCalls.single { it.first.id == service.id }
            call.second shouldBe configuration
        }

        @Test
        fun `update logs the configuration change with the manager's entries below it`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "logged", emptyMap(), permissions(tenant))
            validatingServiceManager.afterUpdateMessages =
                listOf(
                    ActivityLogMessage("something was added"),
                    ActivityLogMessage("something went wrong", ActivityLogSeverity.error),
                )

            try {
                serviceService.update(service.id, mapOf("image" to "nginx"), permissions(tenant))
            } finally {
                validatingServiceManager.afterUpdateMessages = emptyList()
            }

            val entries = activityLogService.logs(adminPermissions(), service.id).entries
            entries.map { it.line } shouldBe
                listOf(
                    "configuration for service 'logged' was updated new version is 1",
                    "something was added",
                    "something went wrong",
                    "service 'logged' (${service.resourceId.id}) created (validating)",
                )
            entries.map { it.parent } shouldBe listOf(null, entries.first().id, entries.first().id, null)
            entries.map { it.severity } shouldBe
                listOf(ActivityLogSeverity.info, ActivityLogSeverity.info, ActivityLogSeverity.error, ActivityLogSeverity.info)
        }

        @Test
        fun `an update whose manager reports nothing logs a single entry`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "quiet", emptyMap(), permissions(tenant))

            serviceService.update(service.id, mapOf("image" to "nginx"), permissions(tenant))

            val entries = activityLogService.logs(adminPermissions(), service.id).entries
            entries.map { it.line } shouldBe
                listOf(
                    "configuration for service 'quiet' was updated new version is 1",
                    "service 'quiet' (${service.resourceId.id}) created (validating)",
                )
        }

        @Test
        fun `a rejected create does not invoke afterCreate`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                serviceService.create(
                    tenant.id,
                    "validating",
                    "rejected-hook",
                    mapOf("reject" to true),
                    permissions(tenant),
                )
            }

            validatingServiceManager.afterCreateCalls.none { it.first.name == ServiceName("rejected-hook") } shouldBe true
        }

        @Test
        fun `creating a page service deploys it into the tenant's default environment`() {
            val tenant = provisionTenant()

            val service = pagesService(tenant, "deployed-page")

            deploymentService.list(permissions(tenant)).count { it.service.id == service.id } shouldBe 1
        }

        @Test
        fun `updating a page service deploys it again`() {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "redeployed-page")

            serviceService.update(service.id, emptyMap(), permissions(tenant))

            deploymentService.list(permissions(tenant)).count { it.service.id == service.id } shouldBe 2
        }

        @Test
        fun `listByType returns only services of the given type`() {
            val tenant = provisionTenant()
            pagesService(tenant, "site-a")
            serviceService.create(tenant.id, "validating", "other", emptyMap(), permissions(tenant))

            val pages = serviceService.listByType(tenant.id, "pages", permissions(tenant))

            pages.map { it.name } shouldBe listOf(ServiceName("site-a"))
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            pagesService(tenantA, "service-a")
            pagesService(tenantB, "service-b")

            serviceService.list(tenantA.id, permissions(tenantA)) shouldHaveSize 1
        }
    }

/** Test-only manager whose validation rejects any configuration carrying a `reject` key. */
class ValidatingServiceManager : ServiceManager {
    override val type = "validating"

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "Validating",
                listOf(
                    ConfigurationWizardStep(
                        id = "step",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = "basic",
                                    type = ConfigurationOptionContainerType.vertical,
                                    options = listOf(TextConfigurationOption("name")),
                                ),
                            ),
                    ),
                ),
            ),
            ServiceFrontendConfigurationEditor(
                "Validating",
                listOf(
                    ConfigurationOptionContainer(
                        id = "basic",
                        type = ConfigurationOptionContainerType.vertical,
                        options = listOf(TextConfigurationOption("name")),
                    ),
                ),
            ),
        )

    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ) = rejectionErrors(configuration)

    override fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ) = rejectionErrors(configuration)

    override fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ) = rejectionErrors(attributes)

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        afterCreateCalls.add(service to configuration)
    }

    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> {
        afterUpdateCalls.add(service to configuration)
        return afterUpdateMessages
    }

    val afterCreateCalls = mutableListOf<Pair<ServiceEntity, Map<String, Any>>>()
    val afterUpdateCalls = mutableListOf<Pair<ServiceEntity, Map<String, Any>>>()

    /** What [afterUpdate] hands back; the bean is shared, so a test that sets it also resets it. */
    var afterUpdateMessages: List<ActivityLogMessage> = emptyList()

    private fun rejectionErrors(attributes: Map<String, Any>) =
        if (attributes.containsKey("reject")) {
            listOf(ErrorMessage("REJECTED", "configuration", "configuration was rejected"))
        } else {
            emptyList()
        }
}
