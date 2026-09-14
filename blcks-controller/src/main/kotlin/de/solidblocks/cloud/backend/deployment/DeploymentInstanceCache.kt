package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

/**
 * Whether a deployment runs on a machine, answered out of memory.
 *
 * An ansible run reports an event for every task, and every event is held against the deployment it
 * names before it is recorded (see `AnsibleEventsService`). Asked of the database each time, one
 * run of a long playbook costs hundreds of lookups for the one answer.
 *
 * Only a membership that holds is kept. A machine the deployment runs on stays one - instance rows
 * outlive the deployment, and only the purge of a tenant removes them - so a kept answer cannot go
 * stale while its rows are there, and [CacheConfiguration.DEPLOYMENT_INSTANCES] bounds how long it
 * outlives a purge. A no is a different thing: a deployment that does not exist yet is a no now and
 * a yes later, and a kept no would drop the events of its first run.
 *
 * Its own bean rather than a method of [DeploymentService], because Spring's cache runs in a proxy
 * and a call a bean makes to itself does not pass one.
 */
@Component
class DeploymentInstanceCache(
    private val deploymentsRepository: DeploymentsRepository,
) {
    /** See [DeploymentsRepository.hasInstanceOn], which answers this where the cache cannot. */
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
