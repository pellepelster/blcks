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

/**
 * A typed view on the servers table for [EnvironmentServerEntity] alone. It delegates the querying
 * to [ServersRepository] and pins the assignment state in SQL, so a server in another state reads
 * as null or empty rather than as a differently typed entity.
 */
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

    /**
     * The environment servers that still have their machine. A destroyed server reconciles nothing
     * and holds nothing, so the jobs are re-created for these alone after a restart; one whose
     * delete was only asked for is active and gets its destroy job back.
     */
    fun listActive(permissions: ResourcePermissions) = list(permissions, ServersRepository.ACTIVE)

    /** The environment server with [id] that still has its machine, or null. One indexed row. */
    fun getActive(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.RESOURCE_ID.eq(id.id).and(ServersRepository.ACTIVE), 1).singleOrNull()

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ENVIRONMENT.eq(environment.uuid))

    /** All environment servers under a tenant, resolved via the environments of that tenant. */
    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    /**
     * The private addresses the servers of [environment] hold now - what a new address is chosen
     * against, see [de.solidblocks.cloud.model.network.PrivateNetwork].
     *
     * Read in the transaction that [lockAndCountActive] locked the environment row in, thus an
     * address this reports as free is still free when the row that takes it is inserted. Two
     * creates into one environment are ordered against each other by that lock.
     *
     * Counts the servers that hold a machine, the way the count does: a destroyed server gives its
     * address back, and one whose destroy was only asked for keeps its machine and its address.
     */
    fun privateIps(environment: EnvironmentId): Set<String> =
        dsl
            .select(SERVERS.PRIVATE_IP)
            .from(SERVERS)
            .where(SERVERS.ENVIRONMENT.eq(environment.uuid).and(ServersRepository.ACTIVE))
            .fetch()
            .mapNotNull { it.value1() }
            .toSet()

    /**
     * The servers [environment] holds now, with the environment row taken `FOR NO KEY UPDATE`
     * first. What the server limit is decided from: the lock orders the creates of one environment
     * against each other, so two deployments into the same environment cannot each read a free
     * slot and then both take it.
     *
     * `FOR NO KEY UPDATE` and not `FOR UPDATE` for the reason
     * [de.solidblocks.cloud.model.environments.EnvironmentsRepository.create] gives: every insert
     * of a row that references the environment takes `FOR KEY SHARE` on it, which `FOR UPDATE`
     * would conflict with.
     *
     * The lock is held until the calling transaction commits, so the caller has to make the server
     * in that same transaction for the count to still hold.
     *
     * Counts what holds a machine, which is every server that is not deleted: one whose destroy was
     * only asked for still has its machine until the destroy is through.
     */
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
