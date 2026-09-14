package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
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
 * The cache itself, against a repository that counts how often it was asked. Only these two beans:
 * the question is what the proxy does with an answer, not what the database holds.
 */
@SpringBootTest(classes = [CacheConfiguration::class, DeploymentInstanceCache::class])
class DeploymentInstanceCacheTest
    @Autowired
    constructor(
        private val cache: DeploymentInstanceCache,
        private val cacheManager: CacheManager,
    ) {
        @MockitoBean
        val deploymentsRepository: DeploymentsRepository = mock()

        private val deployment = DeploymentResourceId("deploy-1")
        private val server = ServerId(UUID.randomUUID())

        /** One context serves every test of the class, and an entry outlives the test that wrote it. */
        @BeforeEach
        fun emptyTheCache() {
            cacheManager.getCache(CacheConfiguration.DEPLOYMENT_INSTANCES)?.clear()
        }

        @Test
        fun `asks the database once for a deployment the server runs`() {
            `when`(deploymentsRepository.hasInstanceOn(deployment, server)).thenReturn(true)

            cache.runsOn(deployment, server) shouldBe true
            cache.runsOn(deployment, server) shouldBe true

            // what a run reporting an event for every task would otherwise cost
            verify(deploymentsRepository, times(1)).hasInstanceOn(deployment, server)
        }

        @Test
        fun `asks the database again when the deployment is not one the server runs`() {
            `when`(deploymentsRepository.hasInstanceOn(deployment, server)).thenReturn(false)

            cache.runsOn(deployment, server) shouldBe false
            cache.runsOn(deployment, server) shouldBe false

            // a no becomes a yes when the deployment is made; a kept no would drop the events of
            // its first run
            verify(deploymentsRepository, times(2)).hasInstanceOn(deployment, server)
        }

        @Test
        fun `keeps the answers for two servers apart`() {
            val other = ServerId(UUID.randomUUID())
            `when`(deploymentsRepository.hasInstanceOn(deployment, server)).thenReturn(true)
            `when`(deploymentsRepository.hasInstanceOn(deployment, other)).thenReturn(false)

            cache.runsOn(deployment, server) shouldBe true
            // the machine of another tenant must not read the first answer out of the cache
            cache.runsOn(deployment, other) shouldBe false
        }

        @Test
        fun `keeps the answers for two deployments apart`() {
            val otherDeployment = DeploymentResourceId("deploy-2")
            `when`(deploymentsRepository.hasInstanceOn(deployment, server)).thenReturn(true)
            `when`(deploymentsRepository.hasInstanceOn(otherDeployment, server)).thenReturn(false)

            cache.runsOn(deployment, server) shouldBe true
            cache.runsOn(otherDeployment, server) shouldBe false
        }
    }
