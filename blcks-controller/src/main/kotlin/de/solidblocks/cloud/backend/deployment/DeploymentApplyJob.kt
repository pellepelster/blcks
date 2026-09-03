package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.springframework.context.ApplicationContext
import java.util.UUID

/**
 * Applies what a deployment provisions, scheduled as a one-shot by [DeploymentDiffJob]. Like the
 * diff job it only ever runs for the latest deployment of a service/environment pair, and [skip]
 * keeps a run that was already queued from reconciling a deployment that has since been superseded.
 */
class DeploymentApplyJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    val service: DeploymentService,
) : BaseResourceGroupApplyJob<DeploymentEntity, DeploymentId, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentApplyJob::class,
        DeploymentStatus.idle,
        DeploymentStatus.working,
        DeploymentStatus.error,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    /**
     * The machine this deployment runs on, not the deployment itself.
     *
     * [de.solidblocks.cloud.backend.server.ServerApplyJob] applies roles to the same machine, and
     * two ansible runs against one host fight over apt's dpkg lock: the loser fails the play, the
     * run is retried, and the retry collides again. That job locks on the server, which is the
     * machine, so naming the machine here puts both applies under one lock and shedlock runs one
     * and skips the other until its next tick.
     *
     * Only the applies. The diff jobs read role markers over ssh and run no package manager, so
     * they never collided - and holding the machine's lock for them starved the server's own diff,
     * which is what notices a machine that has gone away and has to be rebuilt.
     *
     * A deployment with no machine - a service that provisions no server - has nothing to share
     * and keeps a lock of its own.
     */
    override fun lockName(entity: DeploymentEntity) = (entity.server?.id ?: entity.id).toString()

    /** No provisioning onto a machine the server has not reconciled yet; serverless stays ungated. */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forDeployment(entity)

    /**
     * The events of this deployment's run authenticate as its target server, so a deployment with
     * no server has nothing to report and gets no target.
     */
    override fun ansibleTarget(entity: DeploymentEntity): AnsibleTarget? {
        val server = entity.server ?: return null
        val token =
            applicationContext.getBean(ServerService::class.java).apiSecret(server.id, adminPermissions())
                ?: throw IllegalStateException("server '${server.name.name}' has no api secret to report ansible events with")

        return AnsibleTarget(entity.resourceId, token)
    }

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    override fun afterApply(entity: DeploymentEntity) {
        val serviceManagerRegistry = applicationContext.getBean(ServiceManagerRegistry::class.java)
        val serviceManager =
            serviceManagerRegistry.byType(entity.service.type) ?: throw RuntimeException("service type ${entity.service.type} not found")

        val serviceService = applicationContext.getBean(ServiceService::class.java)
        val service =
            serviceService.get(entity.service.id, adminPermissions())
                ?: throw RuntimeException("deployment ${entity.id.uuid} references unknown service ${entity.service.id.uuid}")
        // the version the deployment pinned, not the service's current one: what is rolled out has
        // to be the configuration this deployment was created from, artifact included
        val configuration =
            serviceService.getConfiguration(entity.service.id, adminPermissions(), entity.version).orEmpty()

        serviceManager.afterDeploy(service, configuration, adminPermissions())
    }
}
