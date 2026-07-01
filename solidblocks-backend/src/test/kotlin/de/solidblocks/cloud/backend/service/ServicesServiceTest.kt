package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINK_VARIABLES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLink
import de.solidblocks.cloud.model.services.ServiceLinkVariable
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        UserService::class,
        ActivityLogService::class,
        TenantsService::class,
        JobManager::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ServicesService::class,
        ServiceManagerRegistry::class,
        DockerService::class,
        PostgresService::class,
        ValidatingServiceManager::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
class ServicesServiceTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVICE_LINK_VARIABLES).execute()
            dsl.deleteFrom(SERVICE_LINKS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(USERS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        private fun provisionTenant(): TenantEntity {
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun dockerService(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(tenant.id, "docker", name, emptyMap(), emptyList(), permissions(tenant))

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = dockerService(tenant, "my-service")

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe "docker"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `linkableServices returns all of the tenant's services by default`() {
            val tenant = provisionTenant()
            dockerService(tenant, "service-a")
            dockerService(tenant, "service-b")

            val linkable = servicesService.linkableServices(tenant.id, "docker", permissions(tenant))

            linkable.map { it.name.name } shouldContainExactlyInAnyOrder listOf("service-a", "service-b")
        }

        @Test
        fun `createFromWizard creates a service of the given type in the default resource group`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("version" to "16")

            val service =
                servicesService.createFromWizard(tenant.id, "postgresql", "pg", configuration, emptyList(), permissions(tenant))

            service.name shouldBe ServiceName("pg")
            service.type shouldBe "postgresql"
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
                    emptyList(),
                    permissions(tenant),
                )
            }

            servicesService.list(tenant.id, permissions(tenant)) shouldHaveSize 0
        }

        @Test
        fun `createFromWizard rejects an unknown service type`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                servicesService.createFromWizard(tenant.id, "unknown", "svc", emptyMap(), emptyList(), permissions(tenant))
            }
        }

        @Test
        fun `update rejects an invalid configuration`() {
            val tenant = provisionTenant()
            val service =
                servicesService.createFromWizard(tenant.id, "validating", "svc", emptyMap(), emptyList(), permissions(tenant))

            shouldThrow<ValidationErrorsException> {
                servicesService.update(service.id, "svc", mapOf("reject" to true), null, permissions(tenant))
            }
        }

        @Test
        fun `update links a service to another and exposes it as a reference`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")
            val b = dockerService(tenant, "svc-b")

            val updated = servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(b.id)), permissions(tenant))!!

            servicesService.get(updated.id, permissions(tenant))!!.links.map { it.id } shouldBe listOf(b.id)
        }

        @Test
        fun `update with null links leaves existing links intact`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")
            val b = dockerService(tenant, "svc-b")
            val linked = servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(b.id)), permissions(tenant))!!

            val renamed = servicesService.update(linked.id, "renamed", emptyMap(), null, permissions(tenant))!!

            servicesService.get(renamed.id, permissions(tenant))!!.links.map { it.id } shouldBe listOf(b.id)
        }

        @Test
        fun `update rejects a self link`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")

            shouldThrow<ValidationErrorsException> {
                servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(a.id)), permissions(tenant))
            }
        }

        @Test
        fun `update rejects an unknown linked service`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")

            shouldThrow<ValidationErrorsException> {
                servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(ServiceId(UUID.randomUUID()))), permissions(tenant))
            }
        }

        @Test
        fun `update rejects a direct circular link`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")
            val b = dockerService(tenant, "svc-b")
            val a2 = servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(b.id)), permissions(tenant))!!

            shouldThrow<ValidationErrorsException> {
                servicesService.update(b.id, "svc-b", emptyMap(), listOf(ServiceLink(a2.id)), permissions(tenant))
            }
        }

        @Test
        fun `update rejects a transitive circular link`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")
            val b = dockerService(tenant, "svc-b")
            val c = dockerService(tenant, "svc-c")
            // build the chain a2 -> b2 -> c on current versions, then closing c -> a2 would cycle
            val b2 = servicesService.update(b.id, "svc-b", emptyMap(), listOf(ServiceLink(c.id)), permissions(tenant))!!
            val a2 = servicesService.update(a.id, "svc-a", emptyMap(), listOf(ServiceLink(b2.id)), permissions(tenant))!!

            shouldThrow<ValidationErrorsException> {
                servicesService.update(c.id, "svc-c", emptyMap(), listOf(ServiceLink(a2.id)), permissions(tenant))
            }
        }

        @Test
        fun `createFromWizard persists links`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")

            val b =
                servicesService.createFromWizard(tenant.id, "docker", "svc-b", emptyMap(), listOf(ServiceLink(a.id)), permissions(tenant))

            servicesService.get(b.id, permissions(tenant))!!.links.map { it.id } shouldBe listOf(a.id)
        }

        private fun postgresService(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(tenant.id, "postgresql", name, mapOf("version" to "16"), emptyList(), permissions(tenant))

        @Test
        fun `update persists the selected link variables and their aliases`() {
            val tenant = provisionTenant()
            val consumer = dockerService(tenant, "app")
            val producer = postgresService(tenant, "db")

            val updated =
                servicesService.update(
                    consumer.id,
                    "app",
                    emptyMap(),
                    listOf(ServiceLink(producer.id, listOf(ServiceLinkVariable("host", "DB_HOST"), ServiceLinkVariable("port")))),
                    permissions(tenant),
                )!!

            servicesService
                .get(updated.id, permissions(tenant))!!
                .links
                .single()
                .variables shouldBe
                listOf(ServiceLinkVariable("host", "DB_HOST"), ServiceLinkVariable("port"))
        }

        @Test
        fun `update rejects a variable the producer does not expose`() {
            val tenant = provisionTenant()
            val consumer = dockerService(tenant, "app")
            val producer = postgresService(tenant, "db")

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        consumer.id,
                        "app",
                        emptyMap(),
                        listOf(ServiceLink(producer.id, listOf(ServiceLinkVariable("nonexistent")))),
                        permissions(tenant),
                    )
                }
            exception.errors.single().code shouldBe "UNKNOWN_LINK_VARIABLE"
        }

        @Test
        fun `update rejects an alias that is not a valid variable name`() {
            val tenant = provisionTenant()
            val consumer = dockerService(tenant, "app")
            val producer = postgresService(tenant, "db")

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        consumer.id,
                        "app",
                        emptyMap(),
                        listOf(ServiceLink(producer.id, listOf(ServiceLinkVariable("host", "1-bad")))),
                        permissions(tenant),
                    )
                }
            exception.errors.single().code shouldBe "INVALID_LINK_VARIABLE_ALIAS"
        }

        @Test
        fun `update rejects the same effective variable name imported from two links`() {
            val tenant = provisionTenant()
            val consumer = dockerService(tenant, "app")
            val db1 = postgresService(tenant, "db1")
            val db2 = postgresService(tenant, "db2")

            val exception =
                shouldThrow<ValidationErrorsException> {
                    servicesService.update(
                        consumer.id,
                        "app",
                        emptyMap(),
                        listOf(
                            ServiceLink(db1.id, listOf(ServiceLinkVariable("host", "DB_HOST"))),
                            ServiceLink(db2.id, listOf(ServiceLinkVariable("port", "DB_HOST"))),
                        ),
                        permissions(tenant),
                    )
                }
            exception.errors.single().code shouldBe "DUPLICATE_LINK_VARIABLE"
        }

        @Test
        fun `delete soft-deletes a service and removes it from the list`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")

            servicesService.delete(a.id, permissions(tenant)) shouldBe true

            servicesService.get(a.id, permissions(tenant)).shouldBeNull()
            servicesService.list(tenant.id, permissions(tenant)).map { it.id } shouldBe emptyList()
        }

        @Test
        fun `delete throws an unbound error when another service links to it`() {
            val tenant = provisionTenant()
            val a = dockerService(tenant, "svc-a")
            val b = dockerService(tenant, "svc-b")
            servicesService.update(b.id, "svc-b", emptyMap(), listOf(ServiceLink(a.id)), permissions(tenant))

            val exception =
                shouldThrow<ValidationErrorsException> { servicesService.delete(a.id, permissions(tenant)) }
            exception.errors.single().code shouldBe "SERVICE_LINKED"
            exception.errors.single().field shouldBe ""

            servicesService.get(a.id, permissions(tenant)).shouldNotBeNull()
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
            dockerService(tenant, "service-a")
            dockerService(tenant, "service-b")

            servicesService.list(tenant.id, permissions(tenant)) shouldHaveSize 2
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = dockerService(tenant, "my-service")

            servicesService.get(created.id, permissions(tenant))?.id shouldBe created.id
            servicesService.get(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `getConfiguration returns the configuration stored by the wizard`() {
            val tenant = provisionTenant()
            val configuration = mapOf<String, Any>("version" to "16")
            val service =
                servicesService.createFromWizard(tenant.id, "postgresql", "pg", configuration, emptyList(), permissions(tenant))

            servicesService.getConfiguration(service.id, permissions(tenant)) shouldBe configuration
            servicesService.getConfiguration(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update persists the given configuration`() {
            val tenant = provisionTenant()
            val service = dockerService(tenant, "my-service")
            val configuration = mapOf<String, Any>("port" to "5432")

            val updated = servicesService.update(service.id, "edited", configuration, null, permissions(tenant))!!

            servicesService.getConfiguration(updated.id, permissions(tenant)) shouldBe configuration
        }

        @Test
        fun `update renames a service in place`() {
            val tenant = provisionTenant()
            val created = dockerService(tenant, "my-service")

            val updated = servicesService.update(created.id, "renamed-service", permissions(tenant))

            updated?.id shouldBe created.id
            updated?.name shouldBe ServiceName("renamed-service")
            servicesService.get(created.id, permissions(tenant))?.name shouldBe ServiceName("renamed-service")
        }

        @Test
        fun `update returns null for an unknown service`() {
            val tenant = provisionTenant()

            servicesService.update(ServiceId(UUID.randomUUID()), "renamed-service", permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update does not affect another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = dockerService(tenantA, "service-a")

            servicesService.update(service.id, "hijacked", permissions(tenantB)).shouldBeNull()
            servicesService.get(service.id, permissions(tenantA))?.name shouldBe ServiceName("service-a")
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            dockerService(tenantA, "service-a")
            dockerService(tenantB, "service-b")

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
                    ConfigurationOptionTabContainer(
                        id = "tab",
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
        )

    override fun validateOnCreate(
        name: String,
        configuration: Map<String, Any>,
    ) = rejectionErrors(configuration)

    override fun validateOnUpdate(
        existing: ServiceEntity,
        name: String,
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
