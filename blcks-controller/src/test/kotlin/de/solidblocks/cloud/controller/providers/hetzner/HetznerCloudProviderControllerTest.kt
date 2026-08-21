package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.controller.providers.hetzner.model.CreateHetznerCloudProviderRequest
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID

class HetznerCloudProviderControllerTest {
    private val providerService = mock(ProviderService::class.java)

    private val secretService = mock(SecretService::class.java)

    private val controller = HetznerCloudProviderController(HetznerCloudProviderService(providerService, secretService))

    @Test
    fun `create creates a hetzner-cloud provider and stores the api key`() {
        val provider =
            ProviderEntity(
                id = ProviderId(UUID.randomUUID()),
                name = ProviderName("provider1"),
                type = "hetzner-cloud",
            )
        `when`(providerService.create("provider1", "hetzner-cloud", adminPermissions())).thenReturn(provider)

        val response =
            controller.create(
                SolidblocksAdminPrincipal,
                CreateHetznerCloudProviderRequest(name = "provider1", apiKey = "the-api-key"),
            )

        response.name shouldBe "provider1"
        response.type shouldBe "hetzner-cloud"
        verify(secretService).create(SecretType.SharedHetznerApiKey, provider.id, "the-api-key")
    }
}
