package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.tenants.TenantEntityReference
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
            mock(DeploymentService::class.java),
            mock(CaddyProxyManager::class.java),
            mock(ServicesService::class.java),
            mock(EnvironmentService::class.java),
            mock(TenantsService::class.java),
            mock(SecretService::class.java),
            mock(DomainsService::class.java),
            mock(S3StorageBackend::class.java),
        )

    @Test
    fun `create wizard declares no extra steps`() {
        service
            .frontendConfiguration()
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
            TenantEntityReference(TenantId(UUID.randomUUID()), TenantResourceId("tenant000001"), TenantName("acme"))

        service.validateOnCreate(tenant, "my-pages", emptyMap()).shouldBeEmpty()
    }
}
