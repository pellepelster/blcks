package de.solidblocks.cloud.backend.admin

import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.RegistrationService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class AdminControllerTest {
    private val controller =
        AdminController(
            mock(RegistrationService::class.java),
            mock(ProviderService::class.java),
            mock(ServerTypeService::class.java),
        )

    @Test
    fun `whoami returns the admin principal`() {
        controller.whoami(SolidblocksAdminPrincipal).principal shouldBe "admin"
    }
}
