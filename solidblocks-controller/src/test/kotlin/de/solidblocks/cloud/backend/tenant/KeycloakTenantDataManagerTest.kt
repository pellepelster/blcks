package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class KeycloakTenantDataManagerTest {
    private val keycloakManager: KeycloakManager = mock()
    private val manager = KeycloakTenantDataManager(keycloakManager)

    @Test
    fun `deleteTenantData removes the group named after the tenant`() {
        `when`(keycloakManager.deleteGroupWithMembers("acme")).thenReturn(true)

        manager.deleteTenantData(TenantName("acme")).shouldBeTrue()

        verify(keycloakManager).deleteGroupWithMembers("acme")
    }

    @Test
    fun `deleteTenantData reports a group that was not fully removed`() {
        `when`(keycloakManager.deleteGroupWithMembers("acme")).thenReturn(false)

        manager.deleteTenantData(TenantName("acme")).shouldBeFalse()
    }

    @Test
    fun `a tenant resource id has nothing stored under it`() {
        manager.deleteTenantData(TenantResourceId("tenant1")).shouldBeTrue()

        verify(keycloakManager, never()).deleteGroupWithMembers(anyString())
    }
}
