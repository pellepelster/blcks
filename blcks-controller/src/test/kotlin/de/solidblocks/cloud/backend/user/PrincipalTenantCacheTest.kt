package de.solidblocks.cloud.backend.user

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID

@SpringBootTest(classes = [CacheConfiguration::class, PrincipalTenantCache::class])
class PrincipalTenantCacheTest
    @Autowired
    constructor(
        private val cache: PrincipalTenantCache,
        private val cacheManager: CacheManager,
    ) {
        @MockitoBean
        val tenantsRepository: TenantsRepository = mock()

        @MockitoBean
        val userRepository: UserRepository = mock()

        private val tenant = TestEntities.TENANT
        private val subject = TestEntities.USER.keycloakSub

        private val user = TestEntities.USER.copy(tenant = tenant.id)

        @BeforeEach
        fun emptyTheCache() {
            cacheManager.getCache(CacheConfiguration.PRINCIPAL_TENANTS)?.clear()
        }

        private fun tenantIsKnown() {
            `when`(tenantsRepository.get(tenant.name, adminPermissions())).thenReturn(tenant)
        }

        @Test
        fun `asks the database once for a token it resolved before`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user)

            cache.resolve(subject, tenant.name) shouldBe PrincipalTenant(tenant.id, tenant.name)
            cache.resolve(subject, tenant.name) shouldBe PrincipalTenant(tenant.id, tenant.name)

            verify(userRepository, times(1)).getBySub(subject)
        }

        @Test
        fun `asks the database again for a subject it has not seen`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(null)

            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }

            verify(userRepository, times(2)).getBySub(subject)
        }

        @Test
        fun `refuses a token naming a tenant its user does not belong to`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user.copy(tenant = TenantId(UUID.randomUUID())))

            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
        }

        @Test
        fun `refuses a token whose tenant does not exist`() {
            `when`(tenantsRepository.get(tenant.name, adminPermissions())).thenReturn(null)

            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
        }

        @Test
        fun `keeps the answers for two subjects apart`() {
            val other = UUID.randomUUID().toString()
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user)
            `when`(userRepository.getBySub(other)).thenReturn(null)

            cache.resolve(subject, tenant.name) shouldBe PrincipalTenant(tenant.id, tenant.name)
            shouldThrow<IllegalStateException> { cache.resolve(other, tenant.name) }
        }

        @Test
        fun `forgets what it resolved, for the wipe of a tenant`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user)
            cache.resolve(subject, tenant.name)

            cache.forget()

            `when`(userRepository.getBySub(subject)).thenReturn(null)
            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
            verify(userRepository, atLeastOnce()).getBySub(subject)
        }
    }
