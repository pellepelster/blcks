package de.solidblocks.cloud.backend.service

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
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

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringService.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http"))
        }

        @Test
        fun `selecting an application keeps the ports the service was created with`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            // what the java-spring editor posts: the artifact alone, no ports in sight
            serviceService.update(service.id, mapOf(JavaSpringService.ARTIFACT to ""), tenant.permissions)

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringService.PORTS] shouldBe
                listOf(mapOf("port" to "8080", "protocol" to "http"))
        }

        @Test
        fun `a created java-spring service says it logs plain text`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            // seeded rather than left out, so the service says what it does with its log from
            // the moment it exists
            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringService.STRUCTURED_LOGGING] shouldBe false
        }

        @Test
        fun `a create that asked for structured logging keeps it`() {
            val tenant = provisionTenant()

            val service =
                serviceService.create(
                    tenant.id,
                    JavaSpringService.TYPE,
                    "app",
                    mapOf(JavaSpringService.STRUCTURED_LOGGING to true),
                    tenant.permissions,
                )

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringService.STRUCTURED_LOGGING] shouldBe true
        }

        @Test
        fun `an update still clears an attribute it posts empty`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, JavaSpringService.TYPE, "app", emptyMap(), tenant.permissions)

            serviceService.update(service.id, mapOf(JavaSpringService.PORTS to emptyList<Map<String, Any>>()), tenant.permissions)

            serviceService.getConfiguration(service.id, tenant.permissions)!![JavaSpringService.PORTS] shouldBe
                emptyList<Map<String, Any>>()
        }
    }
