package de.solidblocks.backend.admin

import de.solidblocks.backend.register.RegistrationService
import de.solidblocks.backend.security.SolidblocksAdminPrincipal
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class AdminControllerTest {
    private val controller = AdminController(mock(RegistrationService::class.java))

    @Test
    fun `whoami returns the admin principal`() {
        controller.whoami(SolidblocksAdminPrincipal).principal shouldBe "admin"
    }
}
