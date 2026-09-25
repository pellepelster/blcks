package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLinksRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.util.UUID

@ActiveProfiles(TEST_PROFILE)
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
        private val serviceLinksRepository: ServiceLinksRepository,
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

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = createPage(serviceService, tenant, "my-service")

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe "pages"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `create creates a service of the given type in the default resource group`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx")

            val service =
                serviceService.create(tenant.id, "validating", "svc", configuration, tenant.permissions)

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
                    tenant.permissions,
                )
            }

            serviceService.list(tenant.id, tenant.permissions) shouldHaveSize 0
        }

        @Test
        fun `create holds the name to the api's rules, not only the model's`() {
            val tenant = provisionTenant()

            // the model would take all three; a page host and a bucket name would not
            listOf("My.Site", "ab", "site_1").forEach { name ->
                val exception =
                    shouldThrow<ValidationErrorsException> {
                        serviceService.create(tenant.id, "pages", name, emptyMap(), tenant.permissions)
                    }
                exception.errors.map { it.field } shouldBe listOf("name")
            }

            serviceService.list(tenant.id, tenant.permissions) shouldHaveSize 0
        }

        @Test
        fun `create refuses a name the tenant already uses, as a validation error on the name`() {
            val tenant = provisionTenant()
            serviceService.create(tenant.id, "validating", "svc", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serviceService.create(tenant.id, "validating", "svc", emptyMap(), tenant.permissions)
                }

            exception.errors.single().code shouldBe ErrorCodes.NAME_TAKEN
            exception.errors.single().field shouldBe "name"
            serviceService.list(tenant.id, tenant.permissions) shouldHaveSize 1
        }

        @Test
        fun `create lets another tenant use the same name`() {
            val tenant = provisionTenant()
            val other = provisionTenant()
            serviceService.create(tenant.id, "validating", "svc", emptyMap(), tenant.permissions)

            serviceService.create(other.id, "validating", "svc", emptyMap(), other.permissions).name shouldBe
                ServiceName("svc")
        }

        @Test
        fun `create rejects an unknown service type`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                serviceService.create(tenant.id, "unknown", "svc", emptyMap(), tenant.permissions)
            }
        }

        @Test
        fun `update rejects an invalid configuration`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "svc", emptyMap(), tenant.permissions)

            shouldThrow<ValidationErrorsException> {
                serviceService.update(service.id, mapOf("reject" to true), tenant.permissions)
            }
        }

        @Test
        fun `delete soft-deletes a service and removes it from the list`() {
            val tenant = provisionTenant()
            val a = serviceService.create(tenant.id, "validating", "svc-a", emptyMap(), tenant.permissions)

            serviceService.delete(a.id, tenant.permissions) shouldBe true

            serviceService.get(a.id, tenant.permissions).shouldBeNull()
            serviceService.list(tenant.id, tenant.permissions).map { it.id } shouldBe emptyList()
        }

        @Test
        fun `delete logs the service it removed as a warning`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, "validating", "svc-logged", emptyMap(), tenant.permissions)

            serviceService.delete(service.id, tenant.permissions) shouldBe true

            // the delete is a soft one, so the entries of the service are still readable
            val entry =
                activityLogService
                    .logs(adminPermissions(), service.id)
                    .items
                    .single { it.line == "${service.logText()} deleted" }
            entry.severity shouldBe ActivityLogSeverity.warning
        }

        @Test
        fun `create schedules the recurring service health check job`() {
            val tenant = provisionTenant()

            val service = createPage(serviceService, tenant, "health-checked")

            scheduler.hasJob("ServiceHealthCheckJob", service) shouldBe true
        }

        @Test
        fun `delete removes the service's scheduled jobs`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "svc-jobs", emptyMap(), tenant.permissions)

            serviceService.delete(service.id, tenant.permissions) shouldBe true

            scheduler.hasJob("ServiceHealthCheckJob", service) shouldBe false
        }

        @Test
        fun `delete throws an unbound error when the service still has an active deployment`(modelTestbed: ModelTestbed) {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "svc-a")
            val environment =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            modelTestbed.serviceEnvironmentsRepository.create(service.id, environment.id, adminPermissions())
            modelTestbed.deploymentsRepository.create(service.id, environment.id, adminPermissions(), version = 0)

            val exception =
                shouldThrow<ValidationErrorsException> { serviceService.delete(service.id, tenant.permissions) }
            exception.errors.single().code shouldBe ErrorCodes.SERVICE_DEPLOYED
            exception.errors.single().field shouldBe ""
            // the refusal names what has to go first
            exception.errors.single().message shouldContain "'${environment.name.name}'"

            serviceService.get(service.id, tenant.permissions).shouldNotBeNull()
        }

        @Test
        fun `delete throws an unbound error while a deployment of the service is being undeployed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> { serviceService.delete(fixture.service.id, adminPermissions()) }
            exception.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_UNDEPLOYING
            exception.errors.single().field shouldBe ""

            serviceService.get(fixture.service.id, adminPermissions()).shouldNotBeNull()
        }

        /** The undeploy is complete when the machine is gone; until then the service stays. */
        @Test
        fun `delete throws an unbound error while the machine of a deleted deployment is being destroyed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            modelTestbed.deploymentsRepository.markDeleted(deployment.id)

            val exception =
                shouldThrow<ValidationErrorsException> { serviceService.delete(fixture.service.id, adminPermissions()) }
            exception.errors.single().code shouldBe ErrorCodes.SERVER_DELETING
            exception.errors.single().field shouldBe ""
            serviceService.get(fixture.service.id, adminPermissions()).shouldNotBeNull()

            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            serviceService.delete(fixture.service.id, adminPermissions()) shouldBe true
            serviceService.get(fixture.service.id, adminPermissions()).shouldBeNull()
        }

        private fun link(target: ServiceEntity) =
            mapOf(
                JavaSpringServiceConfig.LINKS to
                    listOf(
                        mapOf(
                            ServiceLinkConfigurationOption.SERVICE to target.id.uuid.toString(),
                            ServiceLinkConfigurationOption.GROUPS to listOf(PostgresqlStandaloneService.CONNECTION_GROUP),
                        ),
                    ),
            )

        @Test
        fun `update records the services a version links to, and each version keeps its own`() {
            val tenant = provisionTenant()
            val database = serviceService.create(tenant.id, PostgresqlStandaloneService.TYPE, "database-1", emptyMap(), tenant.permissions)
            val app = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            val linked = serviceService.update(app.id, link(database), tenant.permissions)!!
            val unlinked = serviceService.update(app.id, mapOf(JavaSpringServiceConfig.LINKS to emptyList<Any>()), tenant.permissions)!!

            serviceLinksRepository.targets(app.id, linked.version) shouldBe listOf(database.id)
            serviceLinksRepository.targets(app.id, unlinked.version) shouldBe emptyList()
        }

        @Test
        fun `update refuses a link to a service that cannot be linked`() {
            val tenant = provisionTenant()
            val other = serviceService.create(tenant.id, JavaSpringService.TYPE, "other", emptyMap(), tenant.permissions)
            val app = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            val exception = shouldThrow<ValidationErrorsException> { serviceService.update(app.id, link(other), tenant.permissions) }

            exception.errors.single().code shouldBe ErrorCodes.INVALID_LINK
        }

        @Test
        fun `update refuses a link to a variable group the target does not offer`() {
            val tenant = provisionTenant()
            val database = serviceService.create(tenant.id, PostgresqlStandaloneService.TYPE, "database-1", emptyMap(), tenant.permissions)
            val app = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)
            val configuration =
                mapOf(
                    JavaSpringServiceConfig.LINKS to
                        listOf(
                            mapOf(
                                ServiceLinkConfigurationOption.SERVICE to database.id.uuid.toString(),
                                ServiceLinkConfigurationOption.GROUPS to listOf("database:missing"),
                            ),
                        ),
                )

            val exception = shouldThrow<ValidationErrorsException> { serviceService.update(app.id, configuration, tenant.permissions) }

            exception.errors.single().code shouldBe ErrorCodes.INVALID_LINK
            exception.errors.single().message shouldContain "database:missing"
        }

        @Test
        fun `delete throws an unbound error while another service links to the service`() {
            val tenant = provisionTenant()
            val database = serviceService.create(tenant.id, PostgresqlStandaloneService.TYPE, "database-1", emptyMap(), tenant.permissions)
            val app = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)
            serviceService.update(app.id, link(database), tenant.permissions)

            val exception = shouldThrow<ValidationErrorsException> { serviceService.delete(database.id, tenant.permissions) }
            exception.errors.single().code shouldBe ErrorCodes.SERVICE_LINKED
            exception.errors.single().field shouldBe ""
            // the refusal names what has to go first
            exception.errors.single().message shouldContain "'app'"

            serviceService.get(database.id, tenant.permissions).shouldNotBeNull()
        }

        @Test
        fun `delete returns false for an unknown service`() {
            val tenant = provisionTenant()

            serviceService.delete(ServiceId(UUID.randomUUID()), tenant.permissions) shouldBe false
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
            createPage(serviceService, tenant, "service-a")
            createPage(serviceService, tenant, "service-b")

            serviceService.list(tenant.id, tenant.permissions) shouldHaveSize 2
        }

        @Test
        fun `page by name keeps the services whose name contains it, ignoring case`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "shop-frontend")
            createPage(serviceService, tenant, "shop-backend")
            createPage(serviceService, tenant, "blog")
            // another tenant's match stays out
            createPage(serviceService, provisionTenant(), "shop-other")

            val page = serviceService.page(tenant.id, tenant.permissions, 0, 50, name = "SHOP")

            page.items.map { it.name.name } shouldContainExactlyInAnyOrder listOf("shop-frontend", "shop-backend")
            page.total shouldBe 2L
        }

        @Test
        fun `page by name takes wildcards literally`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "service-a")

            serviceService.page(tenant.id, tenant.permissions, 0, 50, name = "%").items.shouldBeEmpty()
            serviceService.page(tenant.id, tenant.permissions, 0, 50, name = "_").items.shouldBeEmpty()
        }

        @Test
        fun `page by name and type keeps only what matches both`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "shop")
            serviceService.create(tenant.id, "validating", "shop-validating", mapOf("image" to "nginx"), tenant.permissions)

            serviceService
                .page(tenant.id, tenant.permissions, 0, 50, type = "pages", name = "shop")
                .items
                .map { it.name.name } shouldBe listOf("shop")
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = createPage(serviceService, tenant, "my-service")

            serviceService.get(created.id, tenant.permissions)?.id shouldBe created.id
            serviceService.get(ServiceId(UUID.randomUUID()), tenant.permissions).shouldBeNull()
        }

        @Test
        fun `getConfiguration returns the configuration stored by the wizard`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx", "port" to "8080")
            val service =
                serviceService.create(tenant.id, "validating", "svc", configuration, tenant.permissions)

            serviceService.getConfiguration(service.id, tenant.permissions) shouldBe configuration
            serviceService.getConfiguration(ServiceId(UUID.randomUUID()), tenant.permissions).shouldBeNull()
        }

        @Test
        fun `update persists the given configuration`() {
            val tenant = provisionTenant()
            val service = createPage(serviceService, tenant, "my-service")
            val configuration = mapOf<String, Any>("port" to "5432")

            val updated = serviceService.update(service.id, configuration, tenant.permissions)!!

            // the pages manager overlays its (empty) domain connections on every read
            serviceService.getConfiguration(updated.id, tenant.permissions) shouldBe
                configuration + ("domains" to emptyList<String>())
        }

        @Test
        fun `update keeps the service name`() {
            val tenant = provisionTenant()
            val created = createPage(serviceService, tenant, "my-service")

            val updated = serviceService.update(created.id, emptyMap(), tenant.permissions)

            updated?.id shouldBe created.id
            updated?.name shouldBe ServiceName("my-service")
            serviceService.get(created.id, tenant.permissions)?.name shouldBe ServiceName("my-service")
        }

        @Test
        fun `update returns null for an unknown service`() {
            val tenant = provisionTenant()

            serviceService.update(ServiceId(UUID.randomUUID()), emptyMap(), tenant.permissions).shouldBeNull()
        }

        @Test
        fun `update does not affect another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = createPage(serviceService, tenantA, "service-a")

            serviceService.update(service.id, mapOf("image" to "hijacked"), tenantB.permissions).shouldBeNull()
            serviceService.get(service.id, tenantA.permissions)?.name shouldBe ServiceName("service-a")
        }

        @Test
        fun `create invokes the manager's afterCreate hook`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("image" to "nginx")

            val service =
                serviceService.create(tenant.id, "validating", "hooked", configuration, tenant.permissions)

            val call = validatingServiceManager.afterCreateCalls.single { it.first.id == service.id }
            call.first.name shouldBe ServiceName("hooked")
            call.second shouldBe configuration
        }

        @Test
        fun `update invokes the manager's afterUpdate hook`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "hooked", emptyMap(), tenant.permissions)
            val configuration = mapOf<String, Any>("image" to "nginx")

            serviceService.update(service.id, configuration, tenant.permissions)

            val call = validatingServiceManager.afterUpdateCalls.single { it.first.id == service.id }
            call.second shouldBe configuration
        }

        @Test
        fun `update logs the configuration change with the manager's entries below it`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "logged", emptyMap(), tenant.permissions)
            validatingServiceManager.afterUpdateMessages =
                listOf(
                    ActivityLogMessage("something was added"),
                    ActivityLogMessage("something went wrong", ActivityLogSeverity.error),
                )

            try {
                serviceService.update(service.id, mapOf("image" to "nginx"), tenant.permissions)
            } finally {
                validatingServiceManager.afterUpdateMessages = emptyList()
            }

            val entries = activityLogService.logs(adminPermissions(), service.id).items
            entries.map { it.line } shouldBe
                listOf(
                    "configuration for ${service.logText()} updated to version 1",
                    "something was added",
                    "something went wrong",
                    "${service.logText()} created (validating)",
                )
            entries.map { it.parent } shouldBe listOf(null, entries.first().id, entries.first().id, null)
            entries.map { it.severity } shouldBe
                listOf(ActivityLogSeverity.info, ActivityLogSeverity.info, ActivityLogSeverity.error, ActivityLogSeverity.info)
        }

        @Test
        fun `an update whose manager reports nothing logs a single entry`() {
            val tenant = provisionTenant()
            val service =
                serviceService.create(tenant.id, "validating", "quiet", emptyMap(), tenant.permissions)

            serviceService.update(service.id, mapOf("image" to "nginx"), tenant.permissions)

            val entries = activityLogService.logs(adminPermissions(), service.id).items
            entries.map { it.line } shouldBe
                listOf(
                    "configuration for ${service.logText()} updated to version 1",
                    "${service.logText()} created (validating)",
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
                    tenant.permissions,
                )
            }

            validatingServiceManager.afterCreateCalls.none { it.first.name == ServiceName("rejected-hook") } shouldBe true
        }

        // a page is rolled out through the deployment endpoint like every other type; creating
        // or updating one changes what is stored, never what is running
        @Test
        fun `creating and updating a page service deploys nothing on its own`() {
            val tenant = provisionTenant()

            val service = createPage(serviceService, tenant, "deployed-page")
            serviceService.update(service.id, emptyMap(), tenant.permissions)

            deploymentService.list(tenant.permissions).count { it.service.id == service.id } shouldBe 0
        }

        @Test
        fun `listByType returns only services of the given type`() {
            val tenant = provisionTenant()
            createPage(serviceService, tenant, "site-a")
            serviceService.create(tenant.id, "validating", "other", emptyMap(), tenant.permissions)

            val pages = serviceService.listByType(tenant.id, "pages", tenant.permissions)

            pages.map { it.name } shouldBe listOf(ServiceName("site-a"))
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            createPage(serviceService, tenantA, "service-a")
            createPage(serviceService, tenantB, "service-b")

            serviceService.list(tenantA.id, tenantA.permissions) shouldHaveSize 1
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
            listOf(ErrorMessage(ErrorCodes.REJECTED, "configuration", "configuration was rejected"))
        } else {
            emptyList()
        }
}
