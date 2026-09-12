package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.core.secret.SecretService
import de.solidblocks.s3.storage.S3StorageBackend
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.util.UUID

class PagesServiceTest {
    private val service =
        PagesService(
            mock(CaddyProxyManager::class.java),
            mock(ServiceService::class.java),
            mock(EnvironmentService::class.java),
            mock(TenantService::class.java),
            mock(SecretService::class.java),
            mock(DomainService::class.java),
            mock(S3StorageBackend::class.java),
            mock(ServiceEnvironmentsRepository::class.java),
            SolidblocksBaseConfiguration(),
        )

    @Test
    fun `create wizard declares no extra steps`() {
        service
            .frontendConfiguration
            .create.steps
            .shouldBeEmpty()
    }

    @Test
    fun `registry wizard for pages is a single step asking only for the name`() {
        val registry = ServiceManagerRegistry(listOf(service))

        val wizard = registry.frontendConfigurations().single { it.type == "pages" }.create

        wizard.steps shouldHaveSize 1
        val step = wizard.steps.single()
        step.id shouldBe ServiceManagerRegistry.STANDARD_SECTION_ID

        val option =
            step.children
                .single()
                .options
                .single()
                .shouldBeInstanceOf<TextConfigurationOption>()
        option.attribute shouldBe "name"
        option.required.shouldBeTrue()
    }

    @Test
    fun `validateOnCreate accepts a name no other page claims`() {
        val tenant =
            TenantEntityReference(TenantId(UUID.randomUUID()), TenantResourceId("tenant000001"), TenantName("acme"), LogsAccountId(1))

        service.validateOnCreate(tenant, "my-pages", emptyMap()).shouldBeEmpty()
    }
}
