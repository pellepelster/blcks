package de.solidblocks.cloud.model.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ANSIBLE_EVENTS
import org.jooq.DSLContext
import org.jooq.JSONB
import org.jooq.Record
import org.springframework.stereotype.Repository
import java.time.ZoneOffset

/**
 * The raw ansible events of a run. Events carry no permissions of their own: they arrive
 * authenticated as the server that emitted them and are read back through the deployment they
 * belong to, so this stores and lists by resource id and nothing else.
 */
@Repository
class AnsibleEventsRepository(
    private val dsl: DSLContext,
) {
    fun create(
        deploymentResourceId: DeploymentResourceId,
        provisionerRunResourceId: ProvisionerRunResourceId,
        event: String,
    ): AnsibleEventEntity {
        val id = newId()
        val created = modelNow()

        dsl
            .insertInto(ANSIBLE_EVENTS)
            .set(ANSIBLE_EVENTS.ID, id)
            .set(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID, deploymentResourceId.id)
            .set(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID, provisionerRunResourceId.id)
            .set(ANSIBLE_EVENTS.EVENT, JSONB.valueOf(event))
            .set(ANSIBLE_EVENTS.CREATED, created)
            .execute()

        return AnsibleEventEntity(id, deploymentResourceId, provisionerRunResourceId, event, created.toInstant())
    }

    /** Everything the deployment's runs reported, oldest first - the order they happened in. */
    fun list(deploymentResourceId: DeploymentResourceId): List<AnsibleEventEntity> =
        dsl
            .selectFrom(ANSIBLE_EVENTS)
            .where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.eq(deploymentResourceId.id))
            .orderBy(ANSIBLE_EVENTS.CREATED.asc())
            .fetch()
            .map { it.toAnsibleEventEntity() }

    /**
     * The events of the deployment's most recent run - the one the newest event belongs to. Runs
     * do not overlap (a deployment's apply holds the entity's lock), so the newest event's run id
     * bounds a complete run. Empty when nothing was ever recorded.
     */
    fun listLatestRun(deploymentResourceId: DeploymentResourceId): List<AnsibleEventEntity> {
        val latestRun =
            dsl
                .select(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID)
                .from(ANSIBLE_EVENTS)
                .where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.eq(deploymentResourceId.id))
                .orderBy(ANSIBLE_EVENTS.CREATED.desc())
                .limit(1)
                .fetchOne(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID) ?: return emptyList()

        return list(deploymentResourceId, ProvisionerRunResourceId(latestRun))
    }

    fun list(
        deploymentResourceId: DeploymentResourceId,
        provisionerRunResourceId: ProvisionerRunResourceId,
    ): List<AnsibleEventEntity> =
        dsl
            .selectFrom(ANSIBLE_EVENTS)
            .where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.eq(deploymentResourceId.id))
            .and(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID.eq(provisionerRunResourceId.id))
            .orderBy(ANSIBLE_EVENTS.CREATED.asc())
            .fetch()
            .map { it.toAnsibleEventEntity() }
}

fun Record.toAnsibleEventEntity() =
    AnsibleEventEntity(
        id = get(ANSIBLE_EVENTS.ID)!!,
        deploymentResourceId = DeploymentResourceId(get(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID)!!),
        provisionerRunResourceId = ProvisionerRunResourceId(get(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID)!!),
        event = get(ANSIBLE_EVENTS.EVENT)!!.data(),
        created = get(ANSIBLE_EVENTS.CREATED)!!.withOffsetSameInstant(ZoneOffset.UTC).toInstant(),
    )
