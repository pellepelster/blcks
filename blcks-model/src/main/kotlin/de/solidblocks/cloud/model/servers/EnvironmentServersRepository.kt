package de.solidblocks.cloud.model.servers

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.transaction.annotation.Transactional

@org.springframework.stereotype.Repository
class EnvironmentServersRepository(
    private val servers: ServersRepository,
    private val dsl: DSLContext,
) : Repository<EnvironmentServerEntity, ServerId> {
    @Transactional
    fun create(
        serverType: ServerTypeId,
        name: String,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        privateIp: String? = null,
    ): EnvironmentServerEntity =
        servers.create(
            serverType,
            name,
            tenant = null,
            environment = environment,
            permissions,
            ServerResourceId(ModelConstants.newResourceId()),
            privateIp,
        ) as EnvironmentServerEntity

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<EnvironmentServerEntity> =
        servers
            .list(permissions, SERVERS.ENVIRONMENT.isNotNull.and(filter ?: DSL.noCondition()), limit)
            .filterIsInstance<EnvironmentServerEntity>()

    override fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ) = servers.get(id, permissions) as? EnvironmentServerEntity

    fun get(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = servers.get(id, permissions) as? EnvironmentServerEntity

    fun listActive(permissions: ResourcePermissions) = list(permissions, ServersRepository.ACTIVE)

    fun getActive(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.RESOURCE_ID.eq(id.id).and(ServersRepository.ACTIVE), 1).singleOrNull()

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ENVIRONMENT.eq(environment.uuid))

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun privateIps(environment: EnvironmentId): Set<String> =
        dsl
            .select(SERVERS.PRIVATE_IP)
            .from(SERVERS)
            .where(SERVERS.ENVIRONMENT.eq(environment.uuid).and(ServersRepository.ACTIVE))
            .fetch()
            .mapNotNull { it.value1() }
            .toSet()

    @Transactional
    fun lockAndCountActive(environment: EnvironmentId): Int {
        dsl
            .selectFrom(ENVIRONMENTS)
            .where(ENVIRONMENTS.ID.eq(environment.uuid))
            .forNoKeyUpdate()
            .fetchOne()

        return dsl.fetchCount(
            SERVERS,
            SERVERS.ENVIRONMENT.eq(environment.uuid).and(ServersRepository.ACTIVE),
        )
    }
}
