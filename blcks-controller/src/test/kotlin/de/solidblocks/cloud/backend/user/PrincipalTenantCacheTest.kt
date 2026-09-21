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

/**
 * The cache itself, against repositories that count how often they were asked. Only these beans:
 * the question is what the proxy does with an answer, not what the database holds.
 */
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

        /** A user of [tenant], which is what makes a resolution hold. */
        private val user = TestEntities.USER.copy(tenant = tenant.id)

        /** One context serves every test of the class, and an entry outlives the test that wrote it. */
        @BeforeEach
        fun emptyTheCache() {
            cacheManager.getCache(CacheConfiguration.PRINCIPAL_TENANTS)?.clear()
        }

        // the exact arguments rather than matchers: `ResourcePermissions` is a data class, and
        // kotlin refuses the null that `any()` hands a parameter that cannot be null
        private fun tenantIsKnown() {
            `when`(tenantsRepository.get(tenant.name, adminPermissions())).thenReturn(tenant)
        }

        @Test
        fun `asks the database once for a token it resolved before`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user)

            cache.resolve(subject, tenant.name) shouldBe PrincipalTenant(tenant.id, tenant.name)
            cache.resolve(subject, tenant.name) shouldBe PrincipalTenant(tenant.id, tenant.name)

            // the two rows every authenticated request would otherwise cost
            verify(userRepository, times(1)).getBySub(subject)
        }

        @Test
        fun `asks the database again for a subject it has not seen`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(null)

            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }

            // a refusal is not an answer: a subject registered a moment later must not stay denied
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
            // the subject of another person must not read the first answer out of the cache
            shouldThrow<IllegalStateException> { cache.resolve(other, tenant.name) }
        }

        @Test
        fun `forgets what it resolved, for the wipe of a tenant`() {
            tenantIsKnown()
            `when`(userRepository.getBySub(subject)).thenReturn(user)
            cache.resolve(subject, tenant.name)

            cache.forget()

            // the rows are gone by the time the wipe calls forget, so the next ask must reach them
            `when`(userRepository.getBySub(subject)).thenReturn(null)
            shouldThrow<IllegalStateException> { cache.resolve(subject, tenant.name) }
            verify(userRepository, atLeastOnce()).getBySub(subject)
        }
    }
