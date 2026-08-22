package de.solidblocks.cloud.model.ansible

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
        deploymentResourceId: String,
        provisionerRunResourceId: String,
        event: String,
    ): AnsibleEventEntity {
        val id = newId()
        val created = modelNow()

        dsl
            .insertInto(ANSIBLE_EVENTS)
            .set(ANSIBLE_EVENTS.ID, id)
            .set(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID, deploymentResourceId)
            .set(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID, provisionerRunResourceId)
            .set(ANSIBLE_EVENTS.EVENT, JSONB.valueOf(event))
            .set(ANSIBLE_EVENTS.CREATED, created)
            .execute()

        return AnsibleEventEntity(id, deploymentResourceId, provisionerRunResourceId, event, created.toInstant())
    }

    /** Everything the deployment's runs reported, oldest first - the order they happened in. */
    fun list(deploymentResourceId: String): List<AnsibleEventEntity> =
        dsl
            .selectFrom(ANSIBLE_EVENTS)
            .where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.eq(deploymentResourceId))
            .orderBy(ANSIBLE_EVENTS.CREATED.asc())
            .fetch()
            .map { it.toAnsibleEventEntity() }

    fun list(
        deploymentResourceId: String,
        provisionerRunResourceId: String,
    ): List<AnsibleEventEntity> =
        dsl
            .selectFrom(ANSIBLE_EVENTS)
            .where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.eq(deploymentResourceId))
            .and(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID.eq(provisionerRunResourceId))
            .orderBy(ANSIBLE_EVENTS.CREATED.asc())
            .fetch()
            .map { it.toAnsibleEventEntity() }
}

fun Record.toAnsibleEventEntity() =
    AnsibleEventEntity(
        id = get(ANSIBLE_EVENTS.ID)!!,
        deploymentResourceId = get(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID)!!,
        provisionerRunResourceId = get(ANSIBLE_EVENTS.PROVISIONER_RUN_RESOURCE_ID)!!,
        event = get(ANSIBLE_EVENTS.EVENT)!!.data(),
        created = get(ANSIBLE_EVENTS.CREATED)!!.withOffsetSameInstant(ZoneOffset.UTC).toInstant(),
    )
