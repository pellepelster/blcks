package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.JavaSpringService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class JavaSpringControllerTest
    @Autowired
    constructor(
        private val controller: JavaSpringController,
        private val serviceService: ServiceService,
        private val deploymentService: DeploymentService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        @Test
        fun `create stores a service of the java-spring type`() {
            val tenant = provisionTenant()

            val response = controller.create(principal(tenant), CreateJavaSpringRequest("checkout"))

            response.name shouldBe "checkout"
            response.type shouldBe JavaSpringService.TYPE
            response.status shouldBe ServiceStatus.unknown
            serviceService
                .get(ServiceId(UUID.fromString(response.id)), permissions(tenant))
                .let { it!!.type shouldBe JavaSpringService.TYPE }
        }

        // unlike a page, a java-spring service is not rolled out on create
        @Test
        fun `create does not deploy the service`() {
            val tenant = provisionTenant()

            val response = controller.create(principal(tenant), CreateJavaSpringRequest("undeployed"))

            val id = ServiceId(UUID.fromString(response.id))
            deploymentService.listActive(id, permissions(tenant)).shouldBeEmpty()
        }

        @Test
        fun `create rejects a malformed name`() {
            val tenant = provisionTenant()

            shouldThrow<IllegalArgumentException> {
                controller.create(principal(tenant), CreateJavaSpringRequest("Not A Name"))
            }
        }

        @Test
        fun `list returns only the tenant's java-spring services`() {
            val tenant = provisionTenant()
            controller.create(principal(tenant), CreateJavaSpringRequest("first"))
            serviceService.create(tenant.id, "pages", "a-page", emptyMap(), permissions(tenant))

            controller.list(principal(tenant)).map { it.name } shouldBe listOf("first")
        }

        @Test
        fun `get refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "not-spring", emptyMap(), permissions(tenant))

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.get(principal(tenant), page.id.uuid)
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
