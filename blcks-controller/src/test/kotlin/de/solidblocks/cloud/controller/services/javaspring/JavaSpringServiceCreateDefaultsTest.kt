package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
@DisableJobs
class JavaSpringServiceCreateDefaultsTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `a created java-spring service listens on 8080 over http`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http", "public" to true))
        }

        @Test
        fun `selecting an application keeps the ports the service was created with`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            // what the java-spring editor posts: the artifact alone, no ports in sight
            serviceService.update(service.id, mapOf(JavaSpringServiceConfig.ARTIFACT to ""), tenant.permissions)

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http", "public" to true))
        }

        @Test
        fun `a created java-spring service says it logs plain text`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            // seeded rather than left out, so the service says what it does with its log from
            // the moment it exists
            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.STRUCTURED_LOGGING] shouldBe false
        }

        @Test
        fun `a create that asked for structured logging keeps it`() {
            val tenant = provisionTenant()

            val service =
                serviceService.create(
                    tenant.id,
                    JavaSpringService.TYPE,
                    "app",
                    mapOf(JavaSpringServiceConfig.STRUCTURED_LOGGING to true),
                    tenant.permissions,
                )

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.STRUCTURED_LOGGING] shouldBe true
        }

        @Test
        fun `a created java-spring service starts with no environment variables`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            // seeded empty rather than left out, like the rest of what the editor shows
            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.ENVIRONMENT] shouldBe
                emptyMap<String, String>()
        }

        /**
         * An update that posts an empty port list is refused rather than stored: a service listens
         * on one port, and clearing the list would leave it listening nowhere. The refusal is what
         * keeps the port, not the seeding, and the stored port is left as it was.
         */
        @Test
        fun `an update that clears the ports is refused`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            shouldThrow<ValidationErrorsException> {
                serviceService.update(
                    service.id,
                    mapOf(JavaSpringServiceConfig.PORTS to emptyList<Map<String, Any>>()),
                    tenant.permissions,
                )
            }.errors.map { it.code to it.field } shouldBe listOf(ErrorCodes.MIN to JavaSpringServiceConfig.PORTS)

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringServiceConfig.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http", "public" to true))
        }
    }
