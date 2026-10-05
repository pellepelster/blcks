package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

@Component
class DeploymentInstanceCache(
    private val deploymentsRepository: DeploymentsRepository,
) {
    @Cacheable(
        CacheConfiguration.DEPLOYMENT_INSTANCES,
        key = "#deployment.id + '/' + #server.uuid",
        unless = "!#result",
    )
    fun runsOn(
        deployment: DeploymentResourceId,
        server: ServerId,
    ): Boolean = deploymentsRepository.hasInstanceOn(deployment, server)
}
