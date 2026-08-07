package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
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
class ServicesServiceTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun pagesService(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(tenant.id, "pages", name, emptyMap(), permissions(tenant))

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = pagesService(tenant, "my-service")

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe "pages"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `createFromWizard creates a service of the given type in the default resource group`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx")

            val service =
                servicesService.createFromWizard(tenant.id, "validating", "svc", configuration, permissions(tenant))

            service.name shouldBe ServiceName("svc")
            service.type shouldBe "validating"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `createFromWizard rejects an invalid configuration without persisting`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                servicesService.createFromWizard(
                    tenant.id,
                    "validating",
                    "rejected",
                    mapOf("reject" to true),
                    permissions(tenant),
                )
            }

            servicesService.list(tenant.id, permissions(tenant)) shouldHaveSize 0
        }

        @Test
        fun `createFromWizard rejects an unknown service type`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                servicesService.createFromWizard(tenant.id, "unknown", "svc", emptyMap(), permissions(tenant))
            }
        }

        @Test
        fun `update rejects an invalid configuration`() {
            val tenant = provisionTenant()
            val service =
                servicesService.createFromWizard(tenant.id, "validating", "svc", emptyMap(), permissions(tenant))

            shouldThrow<ValidationErrorsException> {
                servicesService.update(service.id, mapOf("reject" to true), permissions(tenant))
            }
        }

        @Test
        fun `delete soft-deletes a service and removes it from the list`() {
            val tenant = provisionTenant()
            val a = pagesService(tenant, "svc-a")

            servicesService.delete(a.id, permissions(tenant)) shouldBe true

            servicesService.get(a.id, permissions(tenant)).shouldBeNull()
            servicesService.list(tenant.id, permissions(tenant)).map { it.id } shouldBe emptyList()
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
            modelTestbed.deploymentsRepository.create(service.id, environment.id, adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> { servicesService.delete(service.id, permissions(tenant)) }
            exception.errors.single().code shouldBe "SERVICE_DEPLOYED"
            exception.errors.single().field shouldBe ""

            servicesService.get(service.id, permissions(tenant)).shouldNotBeNull()
        }

        @Test
        fun `delete returns false for an unknown service`() {
            val tenant = provisionTenant()

            servicesService.delete(ServiceId(UUID.randomUUID()), permissions(tenant)) shouldBe false
        }

        @Test
        fun `validateWizardStep rejects invalid step attributes`() {
            shouldThrow<ValidationErrorsException> {
                servicesService.validateWizardStep("validating", "step", mapOf("reject" to true))
            }
        }

        @Test
        fun `validateWizardStep passes for valid step attributes`() {
            servicesService.validateWizardStep("validating", "step", mapOf("image" to "nginx"))
        }

        @Test
        fun `validateWizardStep rejects an unknown service type`() {
            shouldThrow<ValidationErrorsException> {
                servicesService.validateWizardStep("unknown", "step", emptyMap())
            }
        }

        @Test
        fun `list returns the tenant's services`() {
            val tenant = provisionTenant()
            pagesService(tenant, "service-a")
            pagesService(tenant, "service-b")

            servicesService.list(tenant.id, permissions(tenant)) shouldHaveSize 2
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = pagesService(tenant, "my-service")

            servicesService.get(created.id, permissions(tenant))?.id shouldBe created.id
            servicesService.get(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `getConfiguration returns the configuration stored by the wizard`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx", "port" to "8080")
            val service =
                servicesService.createFromWizard(tenant.id, "validating", "svc", configuration, permissions(tenant))

            servicesService.getConfiguration(service.id, permissions(tenant)) shouldBe configuration
            servicesService.getConfiguration(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update persists the given configuration`() {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "my-service")
            val configuration = mapOf<String, Any>("port" to "5432")

            val updated = servicesService.update(service.id, configuration, permissions(tenant))!!

            servicesService.getConfiguration(updated.id, permissions(tenant)) shouldBe configuration
        }

        @Test
        fun `update keeps the service name`() {
            val tenant = provisionTenant()
            val created = pagesService(tenant, "my-service")

            val updated = servicesService.update(created.id, emptyMap(), permissions(tenant))

            updated?.id shouldBe created.id
            updated?.name shouldBe ServiceName("my-service")
            servicesService.get(created.id, permissions(tenant))?.name shouldBe ServiceName("my-service")
        }

        @Test
        fun `update returns null for an unknown service`() {
            val tenant = provisionTenant()

            servicesService.update(ServiceId(UUID.randomUUID()), emptyMap(), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update does not affect another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = pagesService(tenantA, "service-a")

            servicesService.update(service.id, mapOf("image" to "hijacked"), permissions(tenantB)).shouldBeNull()
            servicesService.get(service.id, permissions(tenantA))?.name shouldBe ServiceName("service-a")
        }

        @Test
        fun `listByType returns only services of the given type`() {
            val tenant = provisionTenant()
            pagesService(tenant, "site-a")
            servicesService.createFromWizard(tenant.id, "validating", "other", emptyMap(), permissions(tenant))

            val pages = servicesService.listByType(tenant.id, "pages", permissions(tenant))

            pages.map { it.name } shouldBe listOf(ServiceName("site-a"))
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            pagesService(tenantA, "service-a")
            pagesService(tenantB, "service-b")

            servicesService.list(tenantA.id, permissions(tenantA)) shouldHaveSize 1
        }
    }

/** Test-only manager whose validation rejects any configuration carrying a `reject` key. */
class ValidatingServiceManager : ServiceManager {
    override val type = "validating"

    override fun frontendConfiguration() =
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

    private fun rejectionErrors(attributes: Map<String, Any>) =
        if (attributes.containsKey("reject")) {
            listOf(ErrorMessage("REJECTED", "configuration", "configuration was rejected"))
        } else {
            emptyList()
        }
}
