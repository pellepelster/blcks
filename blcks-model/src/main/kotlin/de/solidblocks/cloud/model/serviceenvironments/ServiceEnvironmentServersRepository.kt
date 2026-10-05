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

@Repository
class ServiceEnvironmentServersRepository(
    private val dsl: DSLContext,
) {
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

    fun list(serviceEnvironment: ServiceEnvironmentId): List<ServiceEnvironmentServerEntity> =
        list(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.eq(serviceEnvironment.uuid))

    fun list(serviceEnvironments: Collection<ServiceEnvironmentId>): List<ServiceEnvironmentServerEntity> {
        if (serviceEnvironments.isEmpty()) {
            return emptyList()
        }

        return list(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.`in`(serviceEnvironments.map { it.uuid }))
    }

    fun getByServer(server: ServerId): ServiceEnvironmentServerEntity? =
        list(SERVICE_ENVIRONMENT_SERVERS.SERVER.eq(server.uuid)).singleOrNull()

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
                    created = it.get(SERVICE_ENVIRONMENT_SERVERS.CREATED)!!.toInstant(),
                    updated = it.get(SERVICE_ENVIRONMENT_SERVERS.UPDATED)?.toInstant(),
                )
            }

    companion object {
        const val DEFAULT_ROLE = "default"
    }
}
