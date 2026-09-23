package de.solidblocks.cloud.controller.services

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.controller.services.keycloakstandalone.KeycloakStandaloneController
import de.solidblocks.cloud.controller.services.keycloakstandalone.KeycloakStandaloneService
import de.solidblocks.cloud.controller.services.keycloakstandalone.model.CreateKeycloakStandaloneRequest
import de.solidblocks.cloud.controller.services.phpfpm.PhpFpmController
import de.solidblocks.cloud.controller.services.phpfpm.PhpFpmService
import de.solidblocks.cloud.controller.services.phpfpm.model.CreatePhpFpmRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * The service types that are offered in the wizard but take no new services yet: `php-fpm` and
 * `keycloak-standalone`. A create is refused through the api, and nothing is stored.
 */
@BackendServiceTest
@DisableJobs
class UnavailableServiceTypesTest
    @Autowired
    constructor(
        private val phpFpmController: PhpFpmController,
        private val keycloakController: KeycloakStandaloneController,
        private val serviceService: ServiceService,
        private val serviceManagerRegistry: ServiceManagerRegistry,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private val notAvailable =
            Triple(ErrorCodes.SERVICE_TYPE_NOT_AVAILABLE, "type", "selected service not available for new accounts")

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun ValidationErrorsException.triples() = errors.map { Triple(it.code, it.field, it.message) }

        @Test
        fun `php-fpm create is refused for every supported version`() {
            val tenant = provisionTenant()

            for (version in listOf("8.3", "8.4", "8.5")) {
                shouldThrow<ValidationErrorsException> {
                    phpFpmController.create(tenantPrincipal(tenant), CreatePhpFpmRequest("php-$version".replace(".", "-"), version))
                }.triples() shouldBe listOf(notAvailable)
            }

            serviceService.listByType(tenant.id, PhpFpmService.TYPE, tenant.permissions).shouldBeEmpty()
        }

        @Test
        fun `php-fpm create without a version takes the default and is refused`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                phpFpmController.create(tenantPrincipal(tenant), CreatePhpFpmRequest("php-default", null))
            }.triples() shouldBe listOf(notAvailable)
        }

        @Test
        fun `php-fpm create reports an unsupported version rather than the refusal`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                phpFpmController.create(tenantPrincipal(tenant), CreatePhpFpmRequest("php-old", "8.2"))
            }.errors.map { it.code to it.field } shouldBe listOf(ErrorCodes.INVALID_CHOICE to PhpFpmService.VERSION)
        }

        @Test
        fun `keycloak-standalone create is refused`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                keycloakController.create(tenantPrincipal(tenant), CreateKeycloakStandaloneRequest("identity"))
            }.triples() shouldBe listOf(notAvailable)

            serviceService.listByType(tenant.id, KeycloakStandaloneService.TYPE, tenant.permissions).shouldBeEmpty()
        }

        @Test
        fun `a malformed name is reported before the refusal`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                keycloakController.create(tenantPrincipal(tenant), CreateKeycloakStandaloneRequest("Not A Name"))
            }.errors.map { it.field } shouldBe listOf("name")
        }

        @Test
        fun `the wizard offers both types, php-fpm with exactly the supported versions`() {
            val configurations = serviceManagerRegistry.frontendConfigurations().associateBy { it.type }

            configurations.keys.containsAll(listOf(PhpFpmService.TYPE, KeycloakStandaloneService.TYPE)) shouldBe true

            val versionOption =
                configurations
                    .getValue(PhpFpmService.TYPE)
                    .create.steps
                    .flatMap { it.children }
                    .flatMap { it.options }
                    .filterIsInstance<ChoiceConfigurationOption<*>>()
                    .single { it.attribute == PhpFpmService.VERSION }

            versionOption.choices.map { it.name } shouldBe listOf("8.3", "8.4", "8.5")
        }
    }
