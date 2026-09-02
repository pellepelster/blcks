package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * The rollouts of a deployment on its machines: one row for each machine the deployment reached.
 *
 * An instance is written by [DeploymentsRepository.create] from the placement slots of the pair,
 * and it is never moved afterwards - a superseded deployment keeps its instances as the record of
 * where it ran.
 *
 * The repository takes no permissions. An instance is read through its deployment, which is
 * permission-checked by [DeploymentsRepository].
 */
@Repository
class DeploymentInstancesRepository(
    private val dsl: DSLContext,
) {
    /**
     * Records that [deployment] rolled out to [server] as the slot [role]/[index].
     *
     * The resource id minted here is the identity of the ansible runs on that machine, so each
     * machine of a deployment has its own run history.
     */
    @Transactional
    fun create(
        deployment: DeploymentId,
        server: ServerId,
        role: String,
        index: Int,
    ): DeploymentInstanceId {
        val id = DeploymentInstanceId(newId())

        dsl
            .insertInto(DEPLOYMENT_INSTANCES)
            .columns(
                DEPLOYMENT_INSTANCES.ID,
                DEPLOYMENT_INSTANCES.RESOURCE_ID,
                DEPLOYMENT_INSTANCES.DEPLOYMENT,
                DEPLOYMENT_INSTANCES.SERVER,
                DEPLOYMENT_INSTANCES.ROLE,
                DEPLOYMENT_INSTANCES.INDEX,
                DEPLOYMENT_INSTANCES.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                deployment.uuid,
                server.uuid,
                role,
                index,
                modelNow(),
            ).execute()

        return id
    }

    /** The instances of the deployment, in the order its machines are counted. */
    fun list(deployment: DeploymentId): List<DeploymentInstanceEntity> = list(DEPLOYMENT_INSTANCES.DEPLOYMENT.eq(deployment.uuid))

    /** The instances of every deployment in [deployments], for filling a page of them in one query. */
    fun list(deployments: Collection<DeploymentId>): List<DeploymentInstanceEntity> {
        if (deployments.isEmpty()) {
            return emptyList()
        }

        return list(DEPLOYMENT_INSTANCES.DEPLOYMENT.`in`(deployments.map { it.uuid }))
    }

    /**
     * Every instance on the machine, the rollouts before the current one included. A machine has at
     * most one instance of an active deployment; the rest are the record of what ran there before.
     */
    fun listByServer(server: ServerId): List<DeploymentInstanceEntity> = list(DEPLOYMENT_INSTANCES.SERVER.eq(server.uuid))

    private fun list(filter: Condition): List<DeploymentInstanceEntity> =
        dsl
            .selectFrom(
                DEPLOYMENT_INSTANCES
                    .join(DEPLOYMENTS)
                    .on(DEPLOYMENT_INSTANCES.DEPLOYMENT.eq(DEPLOYMENTS.ID))
                    .join(SERVERS)
                    .on(DEPLOYMENT_INSTANCES.SERVER.eq(SERVERS.ID)),
            ).where(DSL.noCondition().and(filter))
            .orderBy(DEPLOYMENT_INSTANCES.ROLE.asc(), DEPLOYMENT_INSTANCES.INDEX.asc())
            .fetch()
            .map {
                DeploymentInstanceEntity(
                    id = DeploymentInstanceId(it.get(DEPLOYMENT_INSTANCES.ID)!!),
                    resourceId = DeploymentInstanceResourceId(it.get(DEPLOYMENT_INSTANCES.RESOURCE_ID)!!),
                    deployment =
                        DeploymentEntityReference(
                            DeploymentId(it.get(DEPLOYMENTS.ID)!!),
                            DeploymentResourceId(it.get(DEPLOYMENTS.RESOURCE_ID)!!),
                        ),
                    server =
                        ServerEntityReference(
                            ServerId(it.get(SERVERS.ID)!!),
                            ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!),
                            ServerName(it.get(SERVERS.NAME)!!),
                        ),
                    role = it.get(DEPLOYMENT_INSTANCES.ROLE)!!,
                    index = it.get(DEPLOYMENT_INSTANCES.INDEX)!!,
                    created = it.get(DEPLOYMENT_INSTANCES.CREATED)!!.toInstant(),
                    updated = it.get(DEPLOYMENT_INSTANCES.UPDATED)?.toInstant(),
                )
            }
}
