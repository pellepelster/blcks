package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENT_SERVERS
import de.solidblocks.cloud.model.references.ServerEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * The placement of a service/environment pair: which servers it runs on, and what part each plays.
 *
 * A pair holds one slot per server, and a slot outlives a deployment - and the machine in it, which
 * an undeploy destroys - so a redeploy lands on the servers the pair already has, and a deployment
 * after an undeploy takes the vacant slot over with the machine it brings. Every deployment writes
 * one instance per slot.
 *
 * The repository takes no permissions: a slot is read through the pair or the server, and both of
 * those are permission-checked by their own repositories.
 */
@Repository
class ServiceEnvironmentServersRepository(
    private val dsl: DSLContext,
) {
    /**
     * Adds the server to the pair as the slot [role]/[index].
     *
     * Refused when the pair already fills that slot, and when the server fills a slot of any pair -
     * a server belongs to one pair, which `idx_service_environment_servers_server` enforces. Both
     * refusals are the database's, so no read-then-write races another caller.
     */
    @Transactional
    fun create(
        serviceEnvironment: ServiceEnvironmentId,
        server: ServerId,
        role: String = DEFAULT_ROLE,
        index: Int = 0,
    ): ServiceEnvironmentServerId {
        val id = ServiceEnvironmentServerId(newId())

        dsl
            .insertInto(SERVICE_ENVIRONMENT_SERVERS)
            .columns(
                SERVICE_ENVIRONMENT_SERVERS.ID,
                SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT,
                SERVICE_ENVIRONMENT_SERVERS.SERVER,
                SERVICE_ENVIRONMENT_SERVERS.ROLE,
                SERVICE_ENVIRONMENT_SERVERS.INDEX,
                SERVICE_ENVIRONMENT_SERVERS.CREATED,
            ).values(
                id.uuid,
                serviceEnvironment.uuid,
                server.uuid,
                role,
                index,
                modelNow(),
            ).execute()

        return id
    }

    /**
     * Points the slot at [server], keeping the slot itself: the wireguard identity is scoped to the
     * slot, so a machine that takes a vacant slot over answers with the identity the connect
     * devices of the pair already trust.
     *
     * Only while the slot still holds [previous], so two deployments racing to fill one vacant slot
     * cannot both win - the loser reads false and rolls its machine back, the way the unique index
     * refuses the second machine of a slot that was never vacated.
     */
    @Transactional
    fun replaceServer(
        id: ServiceEnvironmentServerId,
        previous: ServerId,
        server: ServerId,
    ): Boolean =
        dsl
            .update(SERVICE_ENVIRONMENT_SERVERS)
            .set(SERVICE_ENVIRONMENT_SERVERS.SERVER, server.uuid)
            .set(SERVICE_ENVIRONMENT_SERVERS.UPDATED, modelNow())
            .where(SERVICE_ENVIRONMENT_SERVERS.ID.eq(id.uuid))
            .and(SERVICE_ENVIRONMENT_SERVERS.SERVER.eq(previous.uuid))
            .execute() == 1

    /** The slots of the pair, in the order their machines are counted. */
    fun list(serviceEnvironment: ServiceEnvironmentId): List<ServiceEnvironmentServerEntity> =
        list(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.eq(serviceEnvironment.uuid))

    /** The slots of every pair in [serviceEnvironments], for filling a page of pairs in one query. */
    fun list(serviceEnvironments: Collection<ServiceEnvironmentId>): List<ServiceEnvironmentServerEntity> {
        if (serviceEnvironments.isEmpty()) {
            return emptyList()
        }

        return list(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.`in`(serviceEnvironments.map { it.uuid }))
    }

    /**
     * The slot a server fills, or null when it fills none. A server fills one slot by construction
     * (`idx_service_environment_servers_server`), so this is a single row. It turns a server-side
     * caller back into the scope its wireguard identity is kept under.
     */
    fun getByServer(server: ServerId): ServiceEnvironmentServerEntity? =
        list(SERVICE_ENVIRONMENT_SERVERS.SERVER.eq(server.uuid)).singleOrNull()

    /** Drops the slot, freeing its machine to be placed again. */
    @Transactional
    fun delete(id: ServiceEnvironmentServerId): Boolean =
        dsl
            .deleteFrom(SERVICE_ENVIRONMENT_SERVERS)
            .where(SERVICE_ENVIRONMENT_SERVERS.ID.eq(id.uuid))
            .execute() == 1

    private fun list(filter: Condition): List<ServiceEnvironmentServerEntity> =
        dsl
            .selectFrom(
                SERVICE_ENVIRONMENT_SERVERS
                    .join(SERVERS)
                    .on(SERVICE_ENVIRONMENT_SERVERS.SERVER.eq(SERVERS.ID)),
            ).where(DSL.noCondition().and(filter))
            .orderBy(SERVICE_ENVIRONMENT_SERVERS.ROLE.asc(), SERVICE_ENVIRONMENT_SERVERS.INDEX.asc())
            .fetch()
            .map {
                ServiceEnvironmentServerEntity(
                    id = ServiceEnvironmentServerId(it.get(SERVICE_ENVIRONMENT_SERVERS.ID)!!),
                    serviceEnvironment =
                        ServiceEnvironmentId(it.get(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT)!!),
                    server =
                        ServerEntityReference(
                            ServerId(it.get(SERVERS.ID)!!),
                            ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!),
                            ServerName(it.get(SERVERS.NAME)!!),
                        ),
                    role = it.get(SERVICE_ENVIRONMENT_SERVERS.ROLE)!!,
                    index = it.get(SERVICE_ENVIRONMENT_SERVERS.INDEX)!!,
                    serverDeleted = it.get(SERVERS.DELETED)?.toInstant(),
                    serverDeletionRequested = it.get(SERVERS.DELETION_REQUESTED)?.toInstant(),
                    created = it.get(SERVICE_ENVIRONMENT_SERVERS.CREATED)!!.toInstant(),
                    updated = it.get(SERVICE_ENVIRONMENT_SERVERS.UPDATED)?.toInstant(),
                )
            }

    companion object {
        /**
         * The part a machine plays when a service makes no distinction between its machines. Every
         * pair has one slot today, and it is this role at index 0.
         */
        const val DEFAULT_ROLE = "default"
    }
}
